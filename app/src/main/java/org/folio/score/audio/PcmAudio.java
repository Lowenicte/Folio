package org.folio.score.audio;

import android.content.Context;
import android.media.*;
import android.os.SystemClock;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Disk-backed, seekable PCM. Platform codecs do the decoding; no entire track is held in RAM. */
public final class PcmAudio implements AutoCloseable {
  public static final int HEADER = 16;
  private static final int MAGIC = 0x4650434D;
  private static final long CACHE_LIMIT = 512L * 1024 * 1024, FILE_LIMIT = 2L * 1024 * 1024 * 1024;
  private static final Map<String, Integer> pins = new HashMap<>();
  private static final Set<String> discardOnClose = new HashSet<>();
  public final File file;
  public final int rate;
  public final long frames;
  private boolean closed;

  private PcmAudio(File file) throws IOException {
    try (DataInputStream in = new DataInputStream(new FileInputStream(file))) {
      if (in.readInt() != MAGIC || in.readInt() != 1) throw new IOException("音频缓存格式错误");
      rate = in.readInt();
      if (in.readInt() != 2
          || rate < 8000
          || rate > 192000
          || file.length() <= HEADER
          || (file.length() - HEADER) % 4 != 0) throw new IOException("音频缓存不完整");
    }
    this.file = file;
    frames = (file.length() - HEADER) / 4;
    synchronized (pins) {
      pins.merge(file.getPath(), 1, Integer::sum);
    }
    file.setLastModified(System.currentTimeMillis());
  }

  public long durationMs() {
    return frames * 1000 / rate;
  }

  public static PcmAudio prepare(Context context, File input, BooleanSupplier cancelled)
      throws Exception {
    File root = new File(context.getCacheDir(), "practice-pcm-v1");
    if (!root.isDirectory() && !root.mkdirs()) throw new IOException("无法创建音频缓存");
    File target = cacheFile(root, input);
    synchronized (pins) {
      if (target.isFile()) {
        try {
          return new PcmAudio(target);
        } catch (IOException invalid) {
          if (!pins.containsKey(target.getPath())) target.delete();
        }
      }
    }
    File staging = File.createTempFile("decode-", ".part", root);
    try {
      decode(input, staging, cancelled);
      if (cancelled.getAsBoolean()) throw new InterruptedIOException("音频准备已取消");
      synchronized (pins) {
        if (!target.exists() && !staging.renameTo(target)) throw new IOException("无法保存音频缓存");
        PcmAudio result = new PcmAudio(target);
        trim(root);
        return result;
      }
    } finally {
      staging.delete();
    }
  }

  private static File cacheFile(File root, File input) throws Exception {
    String identity = input.getCanonicalPath() + ":" + input.length() + ":" + input.lastModified();
    byte[] hash =
        MessageDigest.getInstance("SHA-256").digest(identity.getBytes(StandardCharsets.UTF_8));
    StringBuilder key = new StringBuilder();
    for (byte b : hash) key.append(String.format(Locale.ROOT, "%02x", b & 255));
    return new File(root, key + ".pcm");
  }

  /** Remove the decoded copy belonging to a deleted score without disturbing active readers. */
  public static void discard(Context context, File input) throws Exception {
    File cached = cacheFile(new File(context.getCacheDir(), "practice-pcm-v1"), input);
    synchronized (pins) {
      if (pins.containsKey(cached.getPath())) discardOnClose.add(cached.getPath());
      else if (cached.exists() && !cached.delete()) throw new IOException("音频缓存无法清理，请关闭播放后重试");
    }
  }

  private static void trim(File root) {
    File[] files = root.listFiles((d, n) -> n.endsWith(".pcm"));
    if (files == null) return;
    Arrays.sort(files, Comparator.comparingLong(File::lastModified));
    long total = 0;
    for (File f : files) total += f.length();
    for (File f : files) {
      if (total <= CACHE_LIMIT) break;
      if (!pins.containsKey(f.getPath())) {
        long bytes = f.length();
        if (f.delete()) total -= bytes;
      }
    }
  }

  @Override
  public void close() {
    synchronized (pins) {
      if (closed) return;
      closed = true;
      int count = pins.getOrDefault(file.getPath(), 1) - 1;
      if (count <= 0) {
        pins.remove(file.getPath());
        if (discardOnClose.remove(file.getPath())) file.delete();
      } else pins.put(file.getPath(), count);
      trim(file.getParentFile());
    }
  }

  private static int integer(MediaFormat f, String key, int fallback) {
    return f.containsKey(key) ? f.getInteger(key) : fallback;
  }

  private static void decode(File input, File output, BooleanSupplier cancelled) throws Exception {
    MediaExtractor extractor = new MediaExtractor();
    MediaCodec codec = null;
    try (Sink sink = new Sink(output)) {
      extractor.setDataSource(input.getPath());
      MediaFormat format = null;
      for (int i = 0; i < extractor.getTrackCount(); i++) {
        MediaFormat candidate = extractor.getTrackFormat(i);
        String mime = candidate.getString(MediaFormat.KEY_MIME);
        if (mime != null && mime.startsWith("audio/")) {
          format = candidate;
          extractor.selectTrack(i);
          break;
        }
      }
      if (format == null) throw new IOException("文件没有可播放的音轨");
      String mime = format.getString(MediaFormat.KEY_MIME);
      sink.skip = Math.max(0, integer(format, "encoder-delay", 0));
      sink.padding = Math.max(0, integer(format, "encoder-padding", 0));
      // Trim explicitly once at the PCM boundary, including on older Android versions.
      format.setInteger("encoder-delay", 0);
      format.setInteger("encoder-padding", 0);
      if ("audio/raw".equals(mime)) {
        sink.configure(format);
        ByteBuffer buffer =
            ByteBuffer.allocate(
                Math.max(
                    65536,
                    Math.min(
                        4 * 1024 * 1024, integer(format, MediaFormat.KEY_MAX_INPUT_SIZE, 65536))));
        while (!cancelled.getAsBoolean()) {
          buffer.clear();
          int size = extractor.readSampleData(buffer, 0);
          if (size < 0) break;
          buffer.position(0).limit(size);
          sink.write(buffer);
          extractor.advance();
        }
      } else {
        format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT);
        codec = MediaCodec.createDecoderByType(mime);
        codec.configure(format, null, null, 0);
        codec.start();
        boolean inputEnd = false, outputEnd = false;
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        long progressAt = SystemClock.elapsedRealtime();
        while (!outputEnd && !cancelled.getAsBoolean()) {
          if (!inputEnd) {
            int index = codec.dequeueInputBuffer(10000);
            if (index >= 0) {
              ByteBuffer buffer = codec.getInputBuffer(index);
              if (buffer == null) throw new IOException("解码器输入不可用");
              buffer.clear();
              int size = extractor.readSampleData(buffer, 0);
              if (size < 0) {
                codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                inputEnd = true;
              } else {
                codec.queueInputBuffer(index, 0, size, Math.max(0, extractor.getSampleTime()), 0);
                extractor.advance();
              }
            }
          }
          int index = codec.dequeueOutputBuffer(info, 10000);
          if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
            sink.configure(codec.getOutputFormat());
            progressAt = SystemClock.elapsedRealtime();
          } else if (index >= 0) {
            try {
              if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                if (sink.rate == 0) sink.configure(codec.getOutputFormat());
                ByteBuffer buffer = codec.getOutputBuffer(index);
                if (buffer == null) throw new IOException("解码器输出不可用");
                buffer.position(info.offset).limit(info.offset + info.size);
                sink.write(buffer);
              }
              outputEnd = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
              progressAt = SystemClock.elapsedRealtime();
            } finally {
              codec.releaseOutputBuffer(index, false);
            }
          }
          if (SystemClock.elapsedRealtime() - progressAt > 30000) throw new IOException("音频解码超时");
        }
      }
      if (cancelled.getAsBoolean()) throw new InterruptedIOException("音频准备已取消");
      sink.finish();
    } finally {
      if (codec != null) codec.release();
      extractor.release();
    }
  }

  private static final class Sink implements AutoCloseable {
    final File file;
    final DataOutputStream output;
    int rate, channels, encoding;
    long frames, skip, padding;
    final byte[] bytes = new byte[65536];
    int size;

    Sink(File file) throws IOException {
      this.file = file;
      output = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(file), 65536));
    }

    void configure(MediaFormat format) throws IOException {
      int newRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
      int newChannels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
      if (newRate < 8000 || newRate > 192000 || newChannels < 1 || newChannels > 2)
        throw new IOException("请使用 8–192 kHz 的单声道或双声道伴奏");
      if (rate != 0 && (newRate != rate || newChannels != channels))
        throw new IOException("暂不支持中途改变采样格式的音轨");
      if (rate == 0) {
        output.writeInt(MAGIC);
        output.writeInt(1);
        output.writeInt(newRate);
        output.writeInt(2);
      }
      rate = newRate;
      channels = newChannels;
      encoding = integer(format, MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT);
      if (encoding != AudioFormat.ENCODING_PCM_16BIT
          && encoding != AudioFormat.ENCODING_PCM_FLOAT
          && encoding != AudioFormat.ENCODING_PCM_8BIT
          && encoding != 21
          && encoding != 22) throw new IOException("解码器输出了不支持的 PCM 格式");
    }

    int sample(ByteBuffer b) {
      if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
        float value = b.getFloat();
        return Float.isFinite(value)
            ? Math.max(-32768, Math.min(32767, Math.round(value * 32767)))
            : 0;
      }
      if (encoding == AudioFormat.ENCODING_PCM_8BIT) return ((b.get() & 255) - 128) << 8;
      if (encoding == 21) {
        b.get();
        return (b.get() & 255) | (b.get() << 8);
      } // packed 24 bit
      if (encoding == 22) return b.getInt() >> 16; // signed 32 bit
      return b.getShort();
    }

    void write(ByteBuffer buffer) throws IOException {
      buffer.order(ByteOrder.LITTLE_ENDIAN);
      int width =
          encoding == AudioFormat.ENCODING_PCM_8BIT
              ? 1
              : encoding == 21 ? 3 : encoding == AudioFormat.ENCODING_PCM_16BIT ? 2 : 4;
      if (buffer.remaining() % (width * channels) != 0) throw new IOException("PCM 数据帧不完整");
      while (buffer.remaining() >= width * channels) {
        int left = sample(buffer), right = channels == 1 ? left : sample(buffer);
        if (skip > 0) {
          skip--;
          continue;
        }
        bytes[size++] = (byte) left;
        bytes[size++] = (byte) (left >> 8);
        bytes[size++] = (byte) right;
        bytes[size++] = (byte) (right >> 8);
        frames++;
        if (frames * 4 > FILE_LIMIT) throw new IOException("伴奏解码后超过 2 GiB，请使用较短的音频");
        if (size == bytes.length) flushBytes();
      }
    }

    void flushBytes() throws IOException {
      output.write(bytes, 0, size);
      size = 0;
      if (file.getParentFile().getUsableSpace() < 32L * 1024 * 1024)
        throw new IOException("存储空间不足，无法准备同步音频");
    }

    void finish() throws IOException {
      flushBytes();
      output.flush();
      if (rate == 0 || frames <= padding) throw new IOException("音轨没有有效声音数据");
      try (RandomAccessFile f = new RandomAccessFile(file, "rw")) {
        f.setLength(HEADER + (frames - padding) * 4);
      }
    }

    public void close() throws IOException {
      output.close();
    }
  }
}
