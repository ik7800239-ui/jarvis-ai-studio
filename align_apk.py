#!/usr/bin/env python3
"""Align all uncompressed (STORED) entries in an APK to 4-byte boundaries (zipalign equivalent)."""
import struct
import sys
import zipfile


def align_apk(src_apk: str, dst_apk: str) -> None:
    with zipfile.ZipFile(src_apk, "r") as zin:
        infos = zin.infolist()
        entries = [(info, zin.read(info.filename)) for info in infos]

    with zipfile.ZipFile(dst_apk, "w") as zout:
        for info, data in entries:
            new_info = zipfile.ZipInfo(info.filename, date_time=info.date_time)
            is_arsc = info.filename == "resources.arsc"
            compress_type = zipfile.ZIP_STORED if is_arsc else info.compress_type
            new_info.compress_type = compress_type
            new_info.external_attr = info.external_attr

            if compress_type == zipfile.ZIP_STORED:
                cur_offset = zout.fp.tell()
                fname_len = len(new_info.filename.encode("utf-8"))
                data_start = cur_offset + 30 + fname_len
                rem = data_start % 4
                if rem != 0:
                    pad_payload_len = 4 - rem
                    new_info.extra = struct.pack("<HH", 0xD935, pad_payload_len) + (b"\x00" * pad_payload_len)

            zout.writestr(new_info, data, compress_type=compress_type)


if __name__ == "__main__":
    if len(sys.argv) != 3:
        print("Usage: align_apk.py <src.apk> <dst.apk>")
        sys.exit(1)
    align_apk(sys.argv[1], sys.argv[2])
