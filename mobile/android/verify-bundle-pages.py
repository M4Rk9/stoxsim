"""Check ELF load segment alignment of 64-bit native libraries packaged in an AAB."""
import struct
import sys
import zipfile

PAGE_SIZE = 16 * 1024
ABI_DIRS = {"arm64-v8a", "x86_64", "riscv64"}


def check_elf(data):
    if data[:6] != b"\x7fELF\x02\x01":
        raise ValueError("expected a little-endian ELF64 library")
    table = struct.unpack_from("<Q", data, 32)[0]
    stride, count = struct.unpack_from("<HH", data, 54)
    if stride < 56 or not count or table + stride * count > len(data):
        raise ValueError("invalid program header table")
    load_segments = 0
    for index in range(count):
        kind, _, offset, address, _, _, _, alignment = struct.unpack_from(
            "<IIQQQQQQ", data, table + index * stride)
        if kind == 1:
            load_segments += 1
            if alignment < PAGE_SIZE or (offset - address) % PAGE_SIZE:
                raise ValueError("LOAD segment incompatible with 16 KB pages")
    if not load_segments:
        raise ValueError("missing LOAD segments")


def main(path):
    checked = 0
    with zipfile.ZipFile(path) as bundle:
        for name in bundle.namelist():
            parts = name.split("/")
            if len(parts) < 4 or parts[-3] != "lib" or parts[-2] not in ABI_DIRS or not name.endswith(".so"):
                continue
            try:
                check_elf(bundle.read(name))
            except (ValueError, struct.error) as error:
                raise SystemExit(f"{name}: {error}") from error
            checked += 1
    print(f"Checked {checked} packaged 64-bit shared libraries for 16 KB ELF alignment.")


if __name__ == "__main__":
    main(sys.argv[1])
