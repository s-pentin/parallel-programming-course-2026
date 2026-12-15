"""Замеры по разделу 7 README. Запуск из lab4: python3 student-java/benchmark.py 1"""
import argparse
import csv
from pathlib import Path
import re
import statistics
import subprocess
import time


LAB = Path(__file__).resolve().parents[1]
SEED = 404
MAP_WORKERS = 4


def measure(level, partitions, log):
    command = ['./student-java/run.sh', '--level', str(level), '--seed', str(SEED),
               '--map-workers', str(MAP_WORKERS), '--partitions', str(partitions)]
    start = time.perf_counter()
    result = subprocess.run(command, cwd=LAB, text=True, stdout=subprocess.PIPE,
                            stderr=subprocess.STDOUT)
    seconds = time.perf_counter() - start
    log.write_text(result.stdout, encoding='utf-8')
    if result.returncode or 'PASS' not in result.stdout:
        raise SystemExit(f'Проверка не пройдена, см. {log}')
    paid, shuffle = re.search(r'PAID=(\d+)\s+shuffle=(\d+)', result.stdout).groups()
    return seconds, int(paid), int(shuffle)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('level', type=int, choices=[1, 2, 4])
    level = parser.parse_args().level
    subprocess.run(['./student-java/build.sh'], cwd=LAB, check=True)
    out = LAB / 'data' / f'level{level}' / time.strftime('%Y-%m-%d_%H-%M-%S')
    out.mkdir(parents=True)
    print(out, flush=True)
    points = [4] if level == 4 else [1, 2, 4, 8, 16]
    with (out / 'runs.csv').open('w', newline='') as runs, (out / 'summary.csv').open('w', newline='') as summary:
        raw = csv.writer(runs, lineterminator='\n')
        totals = csv.writer(summary, lineterminator='\n')
        raw.writerow(['level', 'seed', 'map_workers', 'partitions', 'run', 'seconds', 'paid', 'shuffle', 'log'])
        totals.writerow(['level', 'partitions', 'mean_seconds', 'min_seconds', 'max_seconds', 'mean_shuffle'])
        for p in points:
            times, counts = [], []
            for i in range(1, 4):
                log = out / f'P{p}-{i}.txt'
                seconds, paid, shuffle = measure(level, p, log)
                raw.writerow([level, SEED, MAP_WORKERS, p, i, seconds, paid, shuffle, log.name])
                runs.flush()
                times.append(seconds)
                counts.append(shuffle)
            mean = statistics.mean(times)
            totals.writerow([level, p, mean, min(times), max(times), statistics.mean(counts)])
            print(f'P={p}  среднее {mean:.3f} с  shuffle={counts}', flush=True)


if __name__ == '__main__':
    main()
