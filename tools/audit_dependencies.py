#!/usr/bin/env python3
"""从 CycloneDX 清单生成许可证表，并向 OSV 查询公开组件版本；不读取业务配置。"""
import argparse
import csv
import datetime
import json
import sys
import urllib.request
from pathlib import Path


def request_json(url, data=None):
    """访问 HTTPS JSON API；网络或格式错误直接失败，绝不把未完成扫描当成零漏洞。"""
    payload = None if data is None else json.dumps(data).encode("utf-8")
    request = urllib.request.Request(url, data=payload, headers={
        "Content-Type": "application/json", "User-Agent": "onenet-private-system-audit/1.0"})
    with urllib.request.urlopen(request, timeout=45) as response:
        return json.load(response)


def license_names(component):
    """提取 SBOM 的 SPDX 标识、许可证名称或表达式，未识别时明确标为待人工复核。"""
    names = []
    for entry in component.get("licenses", []):
        license_data = entry.get("license", {})
        names.append(entry.get("expression") or license_data.get("id") or license_data.get("name") or "REVIEW_REQUIRED")
    return " OR ".join(names) if names else "REVIEW_REQUIRED"


def run(bom_path, output):
    """读取完整 BOM、分批查询 OSV，并写入许可证 CSV 和带日期的扫描原始结果。"""
    bom = json.loads(bom_path.read_text(encoding="utf-8"))
    components = [c for c in bom["components"] if c.get("purl", "").startswith("pkg:maven/")]
    output.mkdir(parents=True, exist_ok=True)
    with (output / "licenses.csv").open("w", encoding="utf-8", newline="") as stream:
        writer = csv.writer(stream)
        writer.writerow(["component", "version", "licenses", "purl", "scope"])
        for c in components:
            writer.writerow([c.get("group", "") + ":" + c["name"], c["version"], license_names(c), c["purl"], c.get("scope", "")])
    packages = []
    for offset in range(0, len(components), 50):
        batch = components[offset:offset + 50]
        result = request_json("https://api.osv.dev/v1/querybatch", {"queries": [
            {"package": {"ecosystem": "Maven", "name": c["group"] + ":" + c["name"]}, "version": c["version"]}
            for c in batch]})
        if len(result.get("results", [])) != len(batch):
            raise RuntimeError("OSV returned an incomplete batch")
        for c, item in zip(batch, result["results"]):
            vulnerabilities = []
            for vulnerability in item.get("vulns", []):
                detail = request_json("https://api.osv.dev/v1/vulns/" + vulnerability["id"])
                if not detail.get("withdrawn"):
                    vulnerabilities.append(detail)
            packages.append({"name": c["group"] + ":" + c["name"], "version": c["version"], "vulnerabilities": vulnerabilities})
    report = {"queried_at": datetime.datetime.now(datetime.timezone.utc).isoformat(),
              "source": "https://api.osv.dev/v1/querybatch", "scope": "Resolved Maven components in CycloneDX BOM, including test dependencies",
              "packages": packages}
    (output / "osv.json").write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    count = sum(len(p["vulnerabilities"]) for p in packages)
    unknown = sum(license_names(c) == "REVIEW_REQUIRED" for c in components)
    print(f"OSV: {len(packages)} components, {count} active advisory matches. License metadata missing: {unknown}.")
    return 1 if count or unknown else 0


def main():
    """解析 CLI 路径；扫描失败返回非零状态，适用于 CI 阻止有风险的提交。"""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--bom", type=Path, default=Path("target/bom.json"))
    parser.add_argument("--output", type=Path, default=Path("target/audit"))
    args = parser.parse_args()
    return run(args.bom, args.output)


if __name__ == "__main__":
    sys.exit(main())
