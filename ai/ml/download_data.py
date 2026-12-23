"""Download the Stuard tomato dataset, matching Open-Meteo weather and the
Zenodo greenhouse tomato sensors.

Usage: python download_data.py

Files go to data/raw. Existing files with a matching hash or size are kept.
"""

import fnmatch
import hashlib
import io
import json
import time
import urllib.error
import urllib.request
import zipfile

import config

USER_AGENT = "smart-garden-ml/0.1"


def fetch(url: str) -> bytes:
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(request, timeout=120) as response:
        return response.read()


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def stuard_is_complete() -> bool:
    for name, expected in config.STUARD_SHA256.items():
        path = config.STUARD_RAW / name
        if not path.exists() or sha256(path.read_bytes()) != expected:
            return False
    return True


def download_stuard() -> None:
    if stuard_is_complete():
        print("Stuard dataset: already downloaded.")
        return

    print("Stuard dataset: downloading zip from Mendeley Data...")
    archive = zipfile.ZipFile(io.BytesIO(fetch(config.STUARD_ZIP_URL)))
    config.STUARD_RAW.mkdir(parents=True, exist_ok=True)
    for member in archive.namelist():
        name = member.rsplit("/", 1)[-1]
        if name not in config.STUARD_SHA256:
            continue
        data = archive.read(member)
        if sha256(data) != config.STUARD_SHA256[name]:
            raise RuntimeError(f"SHA-256 mismatch for {name}")
        (config.STUARD_RAW / name).write_bytes(data)
        print(f"  {name}: {len(data)} bytes, hash OK")

    if not stuard_is_complete():
        raise RuntimeError("Stuard dataset is incomplete after download")


def download_open_meteo() -> None:
    if config.OPEN_METEO_RAW.exists():
        print("Open-Meteo history: already downloaded.")
        return

    url = (
        "https://archive-api.open-meteo.com/v1/archive"
        f"?latitude={config.SITE_LAT}&longitude={config.SITE_LON}"
        f"&start_date={config.SEASON_START}&end_date={config.SEASON_END}"
        "&hourly=precipitation,shortwave_radiation"
        "&timezone=UTC"
    )
    print("Open-Meteo history: downloading...")
    data = json.loads(fetch(url))
    if "hourly" not in data:
        raise RuntimeError(f"Unexpected Open-Meteo response: {str(data)[:200]}")
    config.OPEN_METEO_RAW.parent.mkdir(parents=True, exist_ok=True)
    config.OPEN_METEO_RAW.write_text(json.dumps(data), encoding="utf-8")
    print(f"  {len(data['hourly']['time'])} hourly rows")


class HttpRangeFile(io.RawIOBase):
    """Read-only, seekable view of a remote file, fetched with HTTP Range."""

    def __init__(self, url: str):
        self.url = url
        request = urllib.request.Request(url, method="HEAD", headers={"User-Agent": USER_AGENT})
        with urllib.request.urlopen(request, timeout=60) as response:
            self.size = int(response.headers["Content-Length"])
        self.pos = 0
        self.fetched = 0

    def readable(self) -> bool:
        return True

    def seekable(self) -> bool:
        return True

    def tell(self) -> int:
        return self.pos

    def seek(self, offset: int, whence: int = io.SEEK_SET) -> int:
        base = {io.SEEK_SET: 0, io.SEEK_CUR: self.pos, io.SEEK_END: self.size}[whence]
        self.pos = base + offset
        return self.pos

    def readinto(self, buffer) -> int:
        n = min(len(buffer), self.size - self.pos)
        if n <= 0:
            return 0
        headers = {"User-Agent": USER_AGENT, "Range": f"bytes={self.pos}-{self.pos + n - 1}"}
        request = urllib.request.Request(self.url, headers=headers)
        for attempt in range(6):
            try:
                with urllib.request.urlopen(request, timeout=120) as response:
                    if response.status != 206:
                        raise RuntimeError(f"range request not honoured: HTTP {response.status}")
                    data = response.read()
                break
            except (urllib.error.URLError, TimeoutError) as error:
                if attempt == 5:
                    raise
                wait = 5 * 2 ** attempt
                print(f"  {error}; retrying in {wait} s")
                time.sleep(wait)
        buffer[:len(data)] = data
        self.pos += len(data)
        self.fetched += len(data)
        return len(data)


def download_zenodo() -> None:
    """Extract only the sensor workbooks from the 28 GB Zenodo zip.

    zipfile checks the CRC of every member it reads, so a damaged transfer
    raises instead of leaving a bad file. Members already on disk with the
    right size are skipped.
    """
    print("Zenodo tomato dataset: reading the zip index...")
    remote = HttpRangeFile(config.ZENODO_ZIP_URL)
    archive = zipfile.ZipFile(io.BufferedReader(remote, buffer_size=1 << 20))
    root = config.ZENODO_RAW.resolve()
    for info in archive.infolist():
        if info.is_dir() or not any(fnmatch.fnmatch(info.filename, pattern)
                                    for pattern in config.ZENODO_MEMBERS):
            continue
        # Drop the archive's top folder and refuse paths that leave ZENODO_RAW.
        relative = info.filename.split("/", 1)[-1]
        target = (root / relative).resolve()
        if root not in target.parents:
            raise RuntimeError(f"unsafe path in zip: {info.filename}")
        if target.exists() and target.stat().st_size == info.file_size:
            continue
        target.parent.mkdir(parents=True, exist_ok=True)
        partial = target.with_name(target.name + ".part")
        with archive.open(info) as source, open(partial, "wb") as sink:
            while chunk := source.read(1 << 20):
                sink.write(chunk)
        partial.replace(target)
        print(f"  {relative}: {info.file_size} bytes")
    print(f"  done, {remote.fetched / 1e6:.1f} MB transferred")


if __name__ == "__main__":
    download_stuard()
    download_open_meteo()
    download_zenodo()
