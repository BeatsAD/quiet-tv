#!/usr/bin/env python3
"""Build the installation site and its release index from public GitHub releases."""
import argparse
from base64 import b64encode
from datetime import datetime, timezone
import hashlib
from html import escape
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import time
from urllib.request import Request, urlopen
from build_update_manifest import verify_feed
from agent_session import TOOLS, GUIDES

ROOT = Path(__file__).resolve().parents[1]
REPOSITORY = 'https://github.com/BeatsAD/quiet-tv'
API = 'https://api.github.com/repos/BeatsAD/quiet-tv/releases'
SITE = 'https://beatsad.github.io/quiet-tv/'


def fetch_releases():
    releases = []
    page = 1
    while True:
        headers = {'Accept': 'application/vnd.github+json', 'Cache-Control': 'no-cache',
                   'User-Agent': 'QuietTV-Installation-Index'}
        if os.environ.get('GITHUB_TOKEN'):
            headers['Authorization'] = 'Bearer ' + os.environ['GITHUB_TOKEN']
        request = Request(f'{API}?per_page=100&page={page}&check={int(time.time())}', headers=headers)
        with urlopen(request, timeout=30) as response:
            batch = json.load(response)
        if not isinstance(batch, list):
            raise ValueError('GitHub 发布列表不是数组')
        releases.extend(batch)
        if len(batch) < 100:
            return releases
        page += 1


def release_index(releases, profiles=None):
    records = []
    for release in releases:
        # Older published tags carry a build suffix; keep their real tag and URLs.
        match = re.fullmatch(r'v?((?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*))(?:-b[1-9][0-9]*)?', release['tag_name'])
        if release['draft'] or not match:
            continue
        assets = []
        for asset in release['assets']:
            if not asset['name'].lower().startswith(('quiettv_', 'quiet-tv_')) or not asset['name'].lower().endswith('.apk'):
                continue
            if asset['state'] != 'uploaded' or asset['size'] <= 0:
                raise ValueError('公开 APK 附件尚未上传完成：' + asset['name'])
            if not asset['browser_download_url'].startswith(REPOSITORY + '/releases/download/'):
                raise ValueError('APK 下载地址不属于官方仓库')
            digest = asset.get('digest') or ''
            if digest and not re.fullmatch(r'sha256:[a-f0-9]{64}', digest):
                raise ValueError('APK 附件 SHA-256 格式无效')
            entry = {'name': asset['name'], 'label': asset.get('label'),
                           'bytes': asset['size'], 'sha256': digest[7:] if digest else None,
                           'url': asset['browser_download_url'], 'homeMode': 'unknown'}
            profile = (profiles or {}).get(entry['url'])
            if profile:
                if profile['packageName'] == 'home.quiet.tv.scopeqa':
                    continue
                if profile['bytes'] != entry['bytes'] or (entry['sha256'] and profile['sha256'] != entry['sha256']):
                    raise ValueError('公开附件与签名配置不一致：' + asset['name'])
                entry.update({key: profile[key] for key in ('homeMode', 'packageName', 'compatibility', 'minSdk', 'abis', 'versionCode', 'signerSha256', 'sha256')})
            assets.append(entry)
        if not assets:
            continue
        records.append({'versionName': match[1], 'tag': release['tag_name'],
                        'title': release.get('name') or '', 'prerelease': release['prerelease'], 'publishedAt': release['published_at'],
                        'url': release['html_url'], 'assets': assets})
    records.sort(key=lambda item: (tuple(map(int, item['versionName'].split('.'))), item['publishedAt']), reverse=True)
    return {'schemaVersion': 1, 'checkedAt': datetime.now(timezone.utc).isoformat(),
            'source': API, 'latestVersion': records[0]['versionName'] if records else None, 'releases': records}


EDITIONS = {
    'standard': ('Android 5 及以上', '标准版'),
    'legacy14': ('Android 4.0–4.4', '兼容版'),
    'legacy19': ('Android 4.4', '仅适用于 4.4'),
}
MIRRORS = ('gh-proxy.com', 'v4.gh-proxy.org', 'ghfast.top')


def package_cards(release):
    cards = []
    for edition, (system, label) in EDITIONS.items():
        for asset in release['assets']:
            if (asset.get('packageName') != 'home.quiet.tv' or asset['homeMode'] != 'standard'
                    or asset.get('compatibility') != edition):
                continue
            url = asset['url']
            digest = asset['sha256']
            if (not url.startswith(f"{REPOSITORY}/releases/download/{release['tag']}/")
                    or not url.lower().endswith('.apk') or not re.fullmatch('[a-f0-9]{64}', digest or '')):
                continue
            info = '  '.join(filter(None, (label, ' / '.join(asset['abis']),
                                          f"构建 {asset['versionCode']}", f"{asset['bytes'] / 1048576:.1f} MB")))
            integrity = 'sha256-' + b64encode(bytes.fromhex(digest)).decode('ascii')
            cards.append(f'''<article>
  <div><h3>{system}</h3><p>{escape(info)}</p></div>
  <a class="primary" href="{escape(url)}" data-integrity="{integrity}" data-filename="{escape(asset['name'])}"
     aria-label="下载 {system} 安装包">下载</a>
</article>''')
    return '\n'.join(cards) or '<p>请在发行说明中查看安装包。</p>'


def render_downloads(html, index, output):
    release = index['releases'][0] if index['releases'] else None
    url = REPOSITORY + '/releases'
    title = '查看公开版本'
    cards = '<p>暂无公开安装包。</p>'
    if release:
        url += '/tag/' + release['tag']
        title = release['title'] or 'Quiet TV ' + release['versionName']
        cards = package_cards(release)
    # Both the initial page and the background refresh use the same verified links.
    mirrors = ' '.join(MIRRORS)
    panel = (f'<div id="packages" data-checked="{index["checkedAt"]}" '
             f'data-title="{escape(title)}" data-url="{url}" data-mirrors="{mirrors}">{cards}</div>')
    (output / 'downloads.html').write_text('<meta charset="utf-8">' + panel)
    return (html.replace('<!-- packages -->', panel)
            .replace('RELEASE_URL', url).replace('RELEASE_TITLE', escape(title)))


def webp(source, width):
    target = source.with_name(f'{source.stem}-{width}.webp')
    subprocess.run(['cwebp', '-quiet', '-q', '85', '-resize', str(width), '0',
                    str(source), '-o', str(target)], check=True)
    return f'assets/{target.name}?v={hashlib.sha256(target.read_bytes()).hexdigest()[:12]}'


def responsive_images(html, output):
    icon = webp(output / 'assets/quiettv_launcher.png', 96)
    html = html.replace('assets/quiettv_launcher.webp', icon)

    def picture(match):
        original, attributes = match.groups()
        source = output / original
        mobile, desktop = (800, 1600) if source.name == 'desktop.png' else (640, 800)
        return (f'<picture><source type="image/webp" media="(max-width: 600px)" srcset="{webp(source, mobile)}">'
                f'<source type="image/webp" srcset="{webp(source, desktop)}">'
                f'<img src="{original}"{attributes}></picture>')

    return re.sub(r'<img src="(assets/[a-z-]+\.png)"([^>]*)>', picture, html)


def build_site(output, releases):
    feed = verify_feed(ROOT / 'updates/updates.json')
    profiles = {artifact['url']: artifact for release in feed['releases'] for artifact in release['artifacts']}
    modern_feed = ROOT / 'updates/updates-v2.json'
    if modern_feed.is_file():
        profiles.update({a['url']: a for r in verify_feed(modern_feed)['releases'] for a in r['artifacts']})
    independent_feed = ROOT / 'updates/updates-independent.json'
    if independent_feed.is_file():
        independent = verify_feed(independent_feed)
        if any(r['channel'] != 'independent' or any(a['packageName'] != 'home.quiet.tv.scopeqa' for a in r['artifacts']) for r in independent['releases']):
            raise ValueError('2.0 独立清单包含其他更新渠道或包名')
        profiles.update({a['url']: a for r in independent['releases'] for a in r['artifacts']})
    index = release_index(releases, profiles)
    source = ROOT / 'prototypes/install-guide'
    output.mkdir(parents=True, exist_ok=True)
    for name in ('styles.css', 'app.js', 'assets/icon.svg', 'assets/home.jpg', 'assets/desktop.png',
                 'assets/management.png', 'assets/desktop-lock.png', 'assets/children.png', 'assets/tools.png'):
        (output / name).parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(source / name, output / name)
    shutil.copytree(source / 'assets/beetle', output / 'assets/beetle', dirs_exist_ok=True)
    qr_source = '../about/assets/qq-group.webp'
    qr_asset = 'assets/qq-group.webp'
    qr_data = (source / qr_source).read_bytes()
    (output / qr_asset).write_bytes(qr_data)
    logo = 'assets/quiettv_launcher.png'
    shutil.copyfile(ROOT / 'app/src/main/res/drawable-nodpi/quiettv_launcher.png', output / logo)
    for name in ('desktop-settings.png', 'phone-web.png', 'media-wall.png'):
        shutil.copyfile(ROOT / 'docs/assets' / name, output / 'assets' / name)
    index['tools'] = {}
    (output / 'tools').mkdir(exist_ok=True)
    for name in TOOLS:
        data = (ROOT / 'scripts' / name).read_bytes()
        (output / 'tools' / name).write_bytes(data)
        index['tools'][name] = {'url': SITE + 'tools/' + name, 'sha256': hashlib.sha256(data).hexdigest()}
    html = (source / 'index.html').read_text()
    qr_version = hashlib.sha256(qr_data).hexdigest()[:12]
    html = html.replace(f'"{qr_source}"', f'"{qr_asset}?v={qr_version}"')
    prompt = (ROOT / 'docs/AGENT.md').read_text().split('```text\n', 1)[1].split('\n```', 1)[0]
    html = html.replace('<!-- install-request -->', escape(prompt))
    html = responsive_images(html, output)
    html = render_downloads(html, index, output)
    guide = (source / 'beetle.html').read_text()
    for page, content in (('index.html', html), ('beetle.html', guide)):
        for name in ('app.js', 'styles.css'):
            digest = hashlib.sha256((output / name).read_bytes()).hexdigest()[:12]
            content = content.replace(f'"{name}"', f'"{name}?v={digest}"')
        (output / page).write_text(content)
    shutil.copyfile(ROOT / 'updates/updates.json', output / 'updates.json')
    if modern_feed.is_file():
        shutil.copyfile(modern_feed, output / 'updates-v2.json')
    if independent_feed.is_file():
        shutil.copyfile(independent_feed, output / 'updates-independent.json')
    index['guides'] = {}
    by_source = {str((ROOT / source).resolve()): destination for destination, source in GUIDES.items()}
    for destination, source in GUIDES.items():
        source_path = ROOT / source
        def link(match):
            target = match[1]
            if target.startswith(('https:', 'http:', '#')):
                return match[0]
            path, marker, fragment = target.partition('#')
            resolved = (source_path.parent / path).resolve()
            known = by_source.get(str(resolved))
            if known:
                relative = os.path.relpath(output / known, (output / destination).parent)
                return '](' + relative.replace(os.sep, '/') + marker + fragment + ')'
            repository_path = resolved.relative_to(ROOT).as_posix()
            return '](' + REPOSITORY + '/blob/main/' + repository_path + marker + fragment + ')'
        content = re.sub(r'\]\(([^\s)]+)\)', link, source_path.read_text())
        if destination == 'agent.md' and len(content) > 2500:
            raise ValueError('统一入口超过 2500 字符；请将专项内容放入按需说明')
        path = output / destination
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content)
        index['guides'][destination] = {'url': SITE + destination,
                                       'sha256': hashlib.sha256(path.read_bytes()).hexdigest()}
    # Existing shared links remain usable; only maintenance.md is advertised.
    shutil.copyfile(output / 'maintenance.md', output / 'adapt.md')
    (output / 'latest.json').write_text(json.dumps(index, ensure_ascii=False, indent=2) + '\n')
    return index


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--releases', type=Path, help='本地 GitHub 发布 JSON，用于离线检查；省略时实时读取官方 API')
    args = parser.parse_args()
    releases = json.loads(args.releases.read_text()) if args.releases else fetch_releases()
    index = build_site(args.output, releases)
    print(f"已生成安装站点：{args.output}  最新主程序：{index['latestVersion']}  适配发布：{len(index['releases'])}")


if __name__ == '__main__':
    main()
