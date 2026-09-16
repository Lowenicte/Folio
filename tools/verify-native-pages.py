"""Verify every 64-bit native library's ELF load segment alignment in a given APK."""
import struct, sys, zipfile

with zipfile.ZipFile(sys.argv[1]) as apk:
    checked = 0
    for name in apk.namelist():
        if not name.startswith(("lib/arm64-v8a/", "lib/x86_64/")) or not name.endswith(".so"):
            continue
        data = apk.read(name)
        assert data[:6] == b"\x7fELF\x02\x01", name
        table = struct.unpack_from("<Q", data, 32)[0]
        entry, count = struct.unpack_from("<HH", data, 54)
        for offset in range(table, table + entry * count, entry):
            if struct.unpack_from("<I", data, offset)[0] != 1:
                continue
            file_offset, address = struct.unpack_from("<QQ", data, offset + 8)
            alignment = struct.unpack_from("<Q", data, offset + 48)[0]
            assert alignment >= 16384 and file_offset % 16384 == address % 16384, name
        checked += 1
        print("16 KiB ELF OK:", name)
    assert checked > 0
    print("Verified", checked, "64-bit libraries. ZIP alignment is checked separately with zipalign.")
