#!/usr/bin/env python3
"""
Keystore Generator & CI Base64 Injector for GTA Cheats-YV (in.gtacheats.yourview).

Usage:
  1. Generate a new upload keystore + print GitHub Secrets Base64:
       python3 scripts/keystore_injector.py --generate --output /tmp/my-upload-key.jks

  2. Decode KEYSTORE_BASE64 from environment in CI/CD:
       KEYSTORE_BASE64="..." python3 scripts/keystore_injector.py --inject --output my-upload-key.jks
"""

import argparse
import base64
import getpass
import os
import subprocess
import sys
from pathlib import Path


def generate_keystore(output_path: Path, alias: str, dname: str) -> None:
    store_pass = os.environ.get("STORE_PASSWORD") or getpass.getpass("Enter Store Password: ")
    key_pass = os.environ.get("KEY_PASSWORD") or getpass.getpass("Enter Key Password (press Enter to reuse Store Password): ")
    if not key_pass:
        key_pass = store_pass

    if len(store_pass) < 6 or len(key_pass) < 6:
        print("Error: Keytool passwords must be at least 6 characters.", file=sys.stderr)
        sys.exit(1)

    if output_path.exists():
        output_path.unlink()

    cmd = [
        "keytool",
        "-genkeypair",
        "-v",
        "-keystore", str(output_path),
        "-alias", alias,
        "-keyalg", "RSA",
        "-keysize", "2048",
        "-validity", "10000",
        "-storetype", "PKCS12",
        "-storepass", store_pass,
        "-keypass", key_pass,
        "-dname", dname,
    ]
    subprocess.run(cmd, check=True)
    encoded = base64.b64encode(output_path.read_bytes()).decode("ascii")
    print("\n=== KEYSTORE_BASE64 (Copy to GitHub Secret) ===")
    print(encoded)
    print("=== END KEYSTORE_BASE64 ===")


def inject_keystore(output_path: Path, b64_file: Path | None) -> None:
    if b64_file is not None:
        raw_b64 = b64_file.read_text(encoding="utf-8")
    else:
        raw_b64 = os.environ.get("KEYSTORE_BASE64", "")

    cleaned = "".join(raw_b64.split())
    if not cleaned:
        print("Error: KEYSTORE_BASE64 is empty or not set.", file=sys.stderr)
        sys.exit(1)

    decoded = base64.b64decode(cleaned)
    output_path.parent.mkdir(parents=True, exist_ok=True)
    output_path.write_bytes(decoded)
    print(f"Injected keystore ({len(decoded)} bytes) -> {output_path}")


def main() -> None:
    parser = argparse.ArgumentParser(description="GTA Cheats-YV Keystore & Base64 CI Injector")
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--generate", action="store_true", help="Generate upload keystore & print Base64")
    group.add_argument("--inject", action="store_true", help="Decode KEYSTORE_BASE64 into a .jks file")
    parser.add_argument("--output", default="my-upload-key.jks", help="Output .jks path")
    parser.add_argument("--alias", default="upload", help="Key alias (matches build.gradle.kts: upload)")
    parser.add_argument("--dname", default="CN=YourView, OU=Mobile, O=YourView, L=Bengaluru, S=KA, C=IN", help="Distinguished Name")
    parser.add_argument("--b64-file", type=Path, default=None, help="Optional file containing Base64 keystore")
    args = parser.parse_args()

    out = Path(args.output)
    if args.generate:
        generate_keystore(out, args.alias, args.dname)
    else:
        inject_keystore(out, args.b64_file)


if __name__ == "__main__":
    main()
