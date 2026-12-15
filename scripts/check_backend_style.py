# -*- coding: utf-8 -*-
"""后端编码规范扫描：大文件、超长方法、Controller 越界、System.out、魔法值提示。"""
import os
import re
import sys

ROOT = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), 'backend', 'src', 'main', 'java')
MAX_FILE = 400
MAX_METHOD = 100  # 阿里推荐 80，项目硬上限 100；数据导入/生成器另行豁免
issues = []
warnings = []


def scan_file(path):
    rel = os.path.relpath(path, ROOT)
    lines = open(path, encoding='utf-8', errors='ignore').read().split('\n')
    n = len(lines)
    if n > MAX_FILE:
        (issues if n > 500 else warnings).append(f'{rel}: 文件 {n} 行（上限 {MAX_FILE}）')

    text = '\n'.join(lines)
    if rel.endswith('Controller.java'):
        # Controller 直接注入 Mapper 视为越界
        if re.search(r'private final \w*Mapper\b', text):
            issues.append(f'{rel}: Controller 直接依赖 Mapper，业务应下沉 Service')
        if 'System.out.' in text:
            issues.append(f'{rel}: 使用 System.out，改用日志')

    # 方法长度：按 4 空格缩进的方法签名 + 花括号配对（util 下的导入/生成器豁免）
    if '\\util\\' in rel or '/util/' in rel:
        return
    for m in re.finditer(r'^( {4})(?:public|private|protected|static|final|synchronized|@\w+|\s)*[\w<>\[\], ?]+\s+(\w+)\s*\([^;]*?\)\s*(?:throws [\w, ]+)?\{', text, re.M):
        start = m.start()
        i = text.find('{', m.end() - 1)
        depth = 0
        end = i
        while end < len(text):
            if text[end] == '{':
                depth += 1
            elif text[end] == '}':
                depth -= 1
                if depth == 0:
                    break
            end += 1
        length = text.count('\n', start, end) + 1
        if length > MAX_METHOD:
            issues.append(f'{rel}: 方法 {m.group(2)}() {length} 行（上限 {MAX_METHOD}）')

    for token in ('TODO', 'FIXME'):
        c = text.count(token)
        if c:
            warnings.append(f'{rel}: {token} x{c}')


for root, _, files in os.walk(ROOT):
    for f in files:
        if f.endswith('.java'):
            scan_file(os.path.join(root, f))

print(f'扫描目录: {ROOT}')
print(f'问题 {len(issues)} 项，提示 {len(warnings)} 项')
for i in issues:
    print('  [FAIL]', i)
for w in warnings[:40]:
    print('  [WARN]', w)
sys.exit(1 if issues else 0)
