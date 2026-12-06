#!/usr/bin/env python3
"""下载固定版本的官方 Gitleaks，核对官方校验和后扫描当前 Git 历史。"""
import argparse
import hashlib
import io
import platform
import subprocess
import tarfile
import urllib.request
import zipfile
from pathlib import Path

VERSION = "8.30.1"


def download(url):
    """从固定官方 HTTPS 发布地址读取字节；错误直接向调用者报告。"""
    request = urllib.request.Request(url, headers={"User-Agent": "onenet-public-audit/1.0"})
    with urllib.request.urlopen(request, timeout=60) as response:
        return response.read()


def scanner(root):
    """按平台下载固定二进制，只从归档提取明确命名的可执行文件，避免路径穿越。"""
    system = {"Windows": "windows", "Linux": "linux", "Darwin": "darwin"}.get(platform.system())
    machine = {"AMD64": "x64", "x86_64": "x64", "aarch64": "arm64", "arm64": "arm64"}.get(platform.machine())
    if system is None or machine is None:
        raise RuntimeError("Unsupported Gitleaks platform")
    extension = "zip" if system == "windows" else "tar.gz"
    name = f"gitleaks_{VERSION}_{system}_{machine}.{extension}"
    base = f"https://github.com/gitleaks/gitleaks/releases/download/v{VERSION}/"
    checks = download(base + f"gitleaks_{VERSION}_checksums.txt").decode("utf-8")
    expected = next(line.split()[0] for line in checks.splitlines() if line.endswith(name))
    archive = download(base + name)
    if hashlib.sha256(archive).hexdigest() != expected:
        raise RuntimeError("Gitleaks archive checksum mismatch")
    executable = "gitleaks.exe" if system == "windows" else "gitleaks"
    if extension == "zip":
        with zipfile.ZipFile(io.BytesIO(archive)) as bundle:
            data = bundle.read(executable)
    else:
        with tarfile.open(fileobj=io.BytesIO(archive), mode="r:gz") as bundle:
            with bundle.extractfile(executable) as stream:
                data = stream.read()
    path = root / "target/tools" / executable
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(data)
    if system != "windows":
        path.chmod(0o755)
    return path


def main():
    """支持目录预检与提交历史扫描，使用参数数组启动扫描器且开启凭据遮盖。"""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--directory", action="store_true", help="扫描工作目录，默认扫描完整 Git 历史")
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1]
    binary = scanner(root)
    report = root / "target/audit/gitleaks.json"
    report.parent.mkdir(parents=True, exist_ok=True)
    command = [str(binary), "dir" if args.directory else "git", "--redact", "--no-banner",
               "--config", str(root / ".gitleaks.toml"), "--report-format", "json", "--report-path", str(report), "."]
    return subprocess.run(command, cwd=root, check=False).returncode


if __name__ == "__main__":
    raise SystemExit(main())
