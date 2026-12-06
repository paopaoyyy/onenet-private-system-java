#!/usr/bin/env python3
"""离线源码策略检查：字体/外部资源、动态 HTML、危险入口和遗漏的中文函数注释。"""
import re
import sys
from pathlib import Path


def main():
    """扫描源文件并给出违反策略的文件名；只输出位置和规则，不输出可能的敏感值。"""
    root = Path(__file__).resolve().parents[1]
    errors = []
    resources = root / "src/main/resources"
    for path in resources.rglob("*"):
        if path.suffix.lower() in {".woff", ".woff2", ".ttf", ".otf", ".eot"}:
            errors.append(f"{path.relative_to(root)}: bundled font is not permitted")
        if path.suffix in {".html", ".css", ".js"}:
            text = path.read_text(encoding="utf-8")
            if re.search(r"@font-face|@import|https?://|innerHTML|eval\s*\(|new Function\s*\(", text):
                errors.append(f"{path.relative_to(root)}: remote resource or executable HTML policy violation")
    java_files = list((root / "src").rglob("*.java"))
    for path in java_files:
        lines = path.read_text(encoding="utf-8").splitlines()
        for index, line in enumerate(lines):
            # 检查声明行，包括接口抽象方法；忽略控制流、调用表达式和 record 声明。
            if re.match(r"\s*(?:(?:public|private|protected|static|final|synchronized)\s+)*(?:[\w<>\[\].]+\s+)?\w+\([^;]*\)(?:\s+throws [\w, ]+)?\s*(?:\{|;)\s*$", line) and not re.match(r"\s*(?:if|while|switch|for|return|throw|catch|try|record|super|this)\b", line):
                if line.strip().startswith(("assert", "System.", "sendJson", "server.", "properties.", "LOG.", "headers.", "writer.")):
                    continue
                # 真正的声明带访问修饰符、返回类型或大写构造器名。
                if not re.match(r"\s*(?:(?:public|private|protected|static|final|synchronized)\s+)+|\s*(?:void|int|long|boolean|Result|JsonObject|DeviceHttpServer|OneNetDeviceAdapter|DeviceCommand)\s+\w|\s*(?:DeviceHttpServer|OneNetDeviceAdapter|DeviceCommand)\(", line):
                    continue
                context = "\n".join(lines[max(0, index - 12):index])
                if not re.search(r"/\*\*[\s\S]*[\u4e00-\u9fff][\s\S]*\*/", context):
                    errors.append(f"{path.relative_to(root)}:{index + 1}: Chinese method comment missing")
    for error in errors:
        print(error)
    print(f"Source policy checked: {len(java_files)} Java files; {len(errors)} violations.")
    return bool(errors)


if __name__ == "__main__":
    sys.exit(main())
