#!/usr/bin/env python3
"""Package offline license documents for the native About screen and phone settings."""
from pathlib import Path
import base64
import json
import shutil
import sys

ROOT = Path(__file__).resolve().parents[1]


def bundle(output):
    output.mkdir(parents=True, exist_ok=True)
    assets = ROOT / 'app/src/main/assets'
    sections = [('LICENSE', 'about/project-license.txt'),
                ('THIRD_PARTY_NOTICES.md', 'about/third-party-notices.md')]
    for name, asset in sections:
        shutil.copyfile(ROOT / name, output / Path(asset).name)
    if (assets / 'fonts/OFL.txt').is_file():
        sections.append(('OFL.txt', 'fonts/OFL.txt'))
    sections += [(path.name, path.relative_to(assets).as_posix())
                 for path in sorted((assets / 'licenses').iterdir()) if path.is_file()]
    (output / 'license-index.json').write_text(json.dumps(sections, ensure_ascii=False, separators=(',', ':')), encoding='utf-8')
    tmdb = base64.b64encode((assets / 'phone-settings/tmdb.svg').read_bytes()).decode()
    license_page = ('<!doctype html><html lang="zh-CN"><head><meta charset="UTF-8">'
                    '<meta name="viewport" content="width=device-width, initial-scale=1">'
                    '<title>开源许可</title><style>body{margin:32px;margin:5vw;background:#000;color:#fff;font:16px/1.7 sans-serif;font:1.25vw/1.7 sans-serif}a{color:inherit;display:inline-block;padding:6px 12px;border-radius:20px}a:focus{background:#fff;color:rgba(0,0,0,.9);outline:2px solid white;outline-offset:3px;box-shadow:0 0 0 3px #000}a:active{background:rgba(255,255,255,.16)}pre{white-space:pre-wrap;overflow-wrap:anywhere;font:14px/1.7 monospace;font:1.05vw/1.7 monospace}h1{font-size:2vw}h2{font-size:1.4vw}</style></head>'
                    '<body><a href="index.html" autofocus>← 返回版本更新</a><h1>开源许可与致谢</h1><p><img src="data:image/svg+xml;base64,' + tmdb + '" alt="TMDB" width="120"></p><!-- LICENSE_SECTIONS --></body></html>')
    (output / 'license-shell.html').write_text(license_page, encoding='utf-8')
    print(f'Offline licenses bundled: {output}')


if __name__ == '__main__':
    bundle(Path(sys.argv[1]).resolve())
