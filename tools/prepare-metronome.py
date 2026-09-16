"""Reproducible conversion of explicitly CC0 metronome samples to 48 kHz mono PCM.
Download https://stash.reaper.fm/40824/Metronomes.zip, then pass the ZIP path.
Only the six selected samples and the author's credits are used; no application code.
"""
import hashlib, io, json, math, struct, sys, wave, zipfile
from pathlib import Path
root=Path(__file__).resolve().parents[1]
archive=Path(sys.argv[1])
out=root/'app/src/main/assets/metronome';out.mkdir(parents=True,exist_ok=True)
sources={"wood":"Synth_Block_A","stick":"Perc_Stick","quartz":"Perc_MetronomeQuartz"}
manifest={"source":"https://stash.reaper.fm/40824/Metronomes.zip","archive_sha256":hashlib.sha256(archive.read_bytes()).hexdigest(),"license":"CC0-1.0","author":"Ludwig Peter Müller","conversion":"48kHz stereo to mono, trim leading silence below 0.3% peak, peak -1 dBFS, trailing 2ms fade","samples":[]}
with zipfile.ZipFile(archive) as z:
 (out/'Credits.txt').write_bytes(z.read('Credits.txt'))
 for sound,filename in sources.items():
  for beat in ('hi','lo'):
   name=f'{filename}_{beat}.wav'; raw=z.read(name)
   with wave.open(io.BytesIO(raw)) as f:
    assert (f.getnchannels(),f.getsampwidth(),f.getframerate())==(2,2,48000)
    stereo=struct.unpack('<'+'h'*(f.getnframes()*2),f.readframes(f.getnframes()))
   mono=[(a+b)/2 for a,b in zip(stereo[::2],stereo[1::2])]
   peak=max(abs(x) for x in mono)
   first=next(i for i,x in enumerate(mono) if abs(x)>peak*.003)
   mono=mono[max(0,first-8):]
   gain=32767*10**(-1/20)/peak
   mono=[int(x*gain*min(1,(len(mono)-1-i)/96)) for i,x in enumerate(mono)]
   data=struct.pack('<'+'h'*len(mono),*mono)
   target=f'{sound}_{beat}.pcm';(out/target).write_bytes(data)
   manifest['samples'].append({"file":target,"source_file":name,"source_sha256":hashlib.sha256(raw).hexdigest(),"sha256":hashlib.sha256(data).hexdigest(),"frames":len(mono)})
 (out/'provenance.json').write_text(json.dumps(manifest,indent=2,ensure_ascii=False)+'\n',encoding='utf-8')
print('Prepared six CC0 samples')
