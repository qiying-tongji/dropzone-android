"""Download and verify the official RN50 Git LFS checkpoint."""
import hashlib
import re
from pathlib import Path

import requests

URL = 'https://huggingface.co/OFA-Sys/chinese-clip-rn50/resolve/main/clip_cn_rn50.pt'
TARGET = Path(__file__).resolve().parents[2] / '.local-android/chinese-clip-weights/clip_cn_rn50.pt'


def main():
    TARGET.parent.mkdir(parents=True, exist_ok=True)
    metadata = requests.get(URL, allow_redirects=False, stream=True, timeout=30)
    metadata.raise_for_status()
    expected = metadata.headers.get('X-Linked-ETag', '').strip('"')
    size = int(metadata.headers.get('X-Linked-Size', '0'))
    metadata.close()
    if not re.fullmatch(r'[0-9a-f]{64}', expected) or size <= 0:
        raise ValueError('Missing official LFS SHA-256 or size')
    partial = TARGET.with_suffix('.part')
    digest = hashlib.sha256()
    written = 0
    with requests.get(URL, stream=True, timeout=(30, 120)) as response:
        response.raise_for_status()
        with partial.open('wb') as output:
            for chunk in response.iter_content(1024 * 1024):
                if chunk:
                    output.write(chunk)
                    digest.update(chunk)
                    written += len(chunk)
    if written != size or digest.hexdigest() != expected:
        raise ValueError(f'Checkpoint verification failed: {written} bytes, SHA-256 {digest.hexdigest()}')
    partial.replace(TARGET)
    print(f'Verified {TARGET}: {written} bytes, SHA-256 {expected}')


if __name__ == '__main__':
    main()
