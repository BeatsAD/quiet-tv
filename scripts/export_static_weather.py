#!/usr/bin/env python3
"""Render 4K JPEGs through Quiet TV's own GLES renderer on a local Android emulator."""
import argparse
import json
from pathlib import Path
import re
import subprocess
import uuid
import zipfile

ROOT = Path(__file__).resolve().parents[1]
GROUPS = {
    'sunny': ('sunny',),
    'cloudy': ('cloudy',),
    'overcast': ('overcast',),
    'fog': ('fog',),
    'light_rain': ('rain', 'lightRain'),
    'heavy_rain': ('heavyRain', 'torrentialRain'),
    'storm': ('storm', 'hail'),
    'light_snow': ('snow', 'flurries'),
    'heavy_snow': ('heavySnow', 'blizzard', 'wintryMix'),
}
PHASES = (('night', -12, True), ('sunrise', 2, True), ('day', 28, True), ('sunset', 2, False))
PACKAGE = 'home.quiet.tv'
RUNNER = PACKAGE + '.test/home.quiet.tv.StaticWeatherExport'


def render_inputs(version):
    shots, groups, aliases = [], {}, {}
    for group, conditions in GROUPS.items():
        anchors = {}
        for phase, altitude, rising in PHASES:
            name = f'{group}_{phase}.jpg'
            shots.append(dict(file=name, scene=conditions[0], altitude=altitude, rising=rising))
            anchors[phase] = dict(altitude=altitude, rising=rising, file=name)
        keyframes = [anchors[phase] for phase in ('night', 'sunrise', 'day')]
        keyframes += [dict(anchors['day'], rising=False), anchors['sunset'], dict(anchors['night'], rising=False)]
        groups[group] = dict(dayDefault=anchors['day']['file'], keyframes=keyframes)
        aliases.update({condition: group for condition in conditions})
    return shots, dict(schema=1, packVersion=version, weatherMapping=aliases, groups=groups)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--adb', default='adb')
    parser.add_argument('--adb-port', type=int, required=True)
    parser.add_argument('--serial', required=True)
    parser.add_argument('--version', default='1.0.0')
    parser.add_argument('--output', type=Path, required=True, help='New output directory')
    args = parser.parse_args()
    if not re.fullmatch(r'emulator-\d+', args.serial):
        parser.error('Export requires a dedicated running emulator')
    if not re.fullmatch(r'[0-9]{1,6}\.[0-9]{1,6}\.[0-9]{1,6}', args.version):
        parser.error('Invalid pack version')
    adb = [args.adb, '-P', str(args.adb_port), '-s', args.serial]
    sdk = subprocess.check_output(adb + ['shell', 'getprop', 'ro.build.version.sdk'], text=True).strip()
    if not sdk.isdigit() or int(sdk) < 21:
        parser.error('The offline renderer needs API 21+ with GLES3')
    subprocess.run(adb + ['shell', 'run-as', PACKAGE, 'id'], check=True, stdout=subprocess.DEVNULL)
    build = ROOT / 'scripts/weather-static/export.gradle'
    subprocess.run([str(ROOT / 'gradlew'), '-I', str(build), ':app:assembleDebugAndroidTest',
                    '--console=plain'], cwd=ROOT, check=True)
    fixture = ROOT / 'app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk'
    subprocess.run(adb + ['install', '-r', str(fixture)], check=True)
    output = args.output.resolve()
    output.mkdir(parents=True, exist_ok=False)
    job = uuid.uuid4().hex
    directory = 'files/weather-export-' + job
    private = adb + ['shell', '-T', 'run-as', PACKAGE]
    subprocess.run(private + ['mkdir', directory], check=True)
    shots, index = render_inputs(args.version)
    assets = ROOT / 'app/src/main/assets/weather-gpu'
    inputs = output / 'render-inputs.zip'
    with zipfile.ZipFile(inputs, 'x', compression=zipfile.ZIP_DEFLATED) as archive:
        for path in sorted(assets.rglob('*')):
            if path.is_file():
                archive.write(path, path.relative_to(assets).as_posix())
        archive.writestr('shots.json', json.dumps(shots))
    with inputs.open('rb') as source:
        subprocess.run(adb + ['shell', '-T', f"run-as {PACKAGE} sh -c 'cat > {directory}/inputs.zip'"],
                       stdin=source, check=True)
    with (output / 'render.log').open('x') as log:
        process = subprocess.Popen(adb + ['shell', 'am', 'instrument', '-w', '-r', '-e', 'job', job, RUNNER],
                                   stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        complete = False
        for line in process.stdout:
            log.write(line)
            log.flush()
            if line.startswith('INSTRUMENTATION_STATUS: stream=') or re.match(r'^\d+/\d+', line):
                print(line.rstrip(), flush=True)
            complete |= 'STATIC_WEATHER_EXPORT_OK' in line
        if process.wait()!=0 or not complete:
            raise RuntimeError(f'Weather render failed. See {output / "render.log"}')
    pack = output / 'frames'
    pack.mkdir()
    for shot in shots:
        name = shot['file']
        with (pack / name).open('xb') as image:
            subprocess.run(adb + ['exec-out', 'run-as', PACKAGE, 'cat', f'{directory}/{name}'],
                           stdout=image, check=True)
    with (pack / 'index.json').open('x') as handle:
        json.dump(index, handle, indent=2)
    print(pack)


if __name__ == '__main__':
    main()
