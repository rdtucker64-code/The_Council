import csv
import ctypes
import io
import os
import sys
import urllib.request

URL = "https://database.lichess.org/lichess_db_puzzle.csv.zst"
OUTPUT_DIR = os.path.join("app", "src", "main", "res", "raw")
OUTPUT_FILE = os.path.join(OUTPUT_DIR, "lichess_100k.csv")
TARGET_COUNT = 15000
MIN_RATING = 600
MAX_RATING = 2200

ARCHIVE_OK = 0
ARCHIVE_EOF = 1

READ_CALLBACK = ctypes.CFUNCTYPE(
    ctypes.c_ssize_t,
    ctypes.c_void_p,
    ctypes.c_void_p,
    ctypes.POINTER(ctypes.c_void_p),
)


class LibArchiveZstdReader(io.RawIOBase):
    def __init__(self, http_resp):
        self.http_resp = http_resp
        self.dll = ctypes.CDLL("archiveint.dll")

        self.dll.archive_read_new.restype = ctypes.c_void_p
        self.dll.archive_read_support_filter_zstd.argtypes = [ctypes.c_void_p]
        self.dll.archive_read_support_format_raw.argtypes = [ctypes.c_void_p]
        self.dll.archive_read_open.argtypes = [
            ctypes.c_void_p,
            ctypes.c_void_p,
            ctypes.c_void_p,
            READ_CALLBACK,
            ctypes.c_void_p,
        ]
        self.dll.archive_read_next_header.argtypes = [
            ctypes.c_void_p,
            ctypes.POINTER(ctypes.c_void_p),
        ]
        self.dll.archive_read_data.argtypes = [
            ctypes.c_void_p,
            ctypes.c_void_p,
            ctypes.c_size_t,
        ]
        self.dll.archive_read_data.restype = ctypes.c_ssize_t
        self.dll.archive_read_free.argtypes = [ctypes.c_void_p]

        self._chunk_buf = None
        self._cb = READ_CALLBACK(self._on_read)

        self.a = self.dll.archive_read_new()
        self.dll.archive_read_support_filter_zstd(self.a)
        self.dll.archive_read_support_format_raw(self.a)

        res = self.dll.archive_read_open(self.a, None, None, self._cb, None)
        if res != ARCHIVE_OK:
            raise RuntimeError(f"archive_read_open failed: {res}")

        entry = ctypes.c_void_p()
        res = self.dll.archive_read_next_header(self.a, ctypes.byref(entry))
        if res != ARCHIVE_OK:
            raise RuntimeError(f"archive_read_next_header failed: {res}")

    def _on_read(self, archive, client_data, buff_ptr):
        data = self.http_resp.read(65536)
        if not data:
            return 0
        self._chunk_buf = ctypes.create_string_buffer(data, len(data))
        buff_ptr[0] = ctypes.cast(self._chunk_buf, ctypes.c_void_p)
        return len(data)

    def readable(self):
        return True

    def readinto(self, b):
        buf = (ctypes.c_char * len(b)).from_buffer(b)
        n = self.dll.archive_read_data(self.a, buf, len(b))
        if n < 0:
            raise RuntimeError(f"archive_read_data error: {n}")
        return n

    def close(self):
        if getattr(self, "a", None):
            self.dll.archive_read_free(self.a)
            self.a = None
        super().close()


def main():
    print("Preparing output directory...")
    os.makedirs(OUTPUT_DIR, exist_ok=True)

    print(f"Connecting to stream: {URL}")
    req = urllib.request.Request(URL, headers={"User-Agent": "CampfireChess/1.0"})
    resp = urllib.request.urlopen(req, timeout=30)

    zstd_raw = LibArchiveZstdReader(resp)
    buffered = io.BufferedReader(zstd_raw)
    text_stream = io.TextIOWrapper(buffered, encoding="utf-8", newline="")

    collected = 0
    print(f"Streaming and filtering puzzles (Elo {MIN_RATING}-{MAX_RATING}) until {TARGET_COUNT:,} collected...")

    with open(OUTPUT_FILE, "w", newline="", encoding="utf-8") as out_file:
        writer = csv.writer(out_file)
        reader = csv.reader(text_stream)

        header = next(reader, None)
        if header:
            writer.writerow(header[:8])

        for row in reader:
            if not row or len(row) < 8:
                continue

            try:
                rating = int(row[3].strip())
            except ValueError:
                continue

            if MIN_RATING <= rating <= MAX_RATING:
                # Keep PuzzleId, FEN, Moves, Rating, empty RD/Pop/Plays, Themes for compact APK size
                writer.writerow([row[0], row[1], row[2], row[3], "", "", "", row[7]])
                collected += 1

                if collected % 2500 == 0:
                    print(f"Progress: {collected:,} / {TARGET_COUNT:,} puzzles saved...")

                if collected >= TARGET_COUNT:
                    break

    text_stream.close()
    resp.close()
    print(f"Done! Successfully saved {collected:,} puzzles to {OUTPUT_FILE}")


if __name__ == "__main__":
    main()
