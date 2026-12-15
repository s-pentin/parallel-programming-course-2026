"""На уровнях 1 и 2 меняем число партиций при четырёх Map. На уровне 4 проверяем только P=4."""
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
PARTITIONS = 4


def measure(level, map_workers, partitions, log):
    command = ['./student-java/run.sh', '--level', str(level), '--seed', str(SEED),
               '--map-workers', str(map_workers), '--partitions', str(partitions)]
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
    parser.add_argument('--vary-map', action='store_true',
                        help='На уровнях 1 и 2 менять число Map (1, 2, 4, 8, 16) при четырёх партициях.')
    args = parser.parse_args()
    level = args.level
    if args.vary_map and level == 4:
        parser.error('--vary-map доступен только на уровнях 1 и 2')

    subprocess.run(['./student-java/build.sh'], cwd=LAB, check=True)
    out = LAB / 'data' / f'level{level}'
    if level in (1, 2):
        out /= 'map-workers' if args.vary_map else 'partitions'
    out /= time.strftime('%Y-%m-%d_%H-%M-%S')
    out.mkdir(parents=True)
    print(out, flush=True)
    points = [PARTITIONS] if level == 4 else [1, 2, 4, 8, 16]
    column, prefix = ('map_workers', 'M') if args.vary_map else ('partitions', 'P')
    with (out / 'runs.csv').open('w', newline='') as runs, (out / 'summary.csv').open('w', newline='') as summary:
        raw = csv.writer(runs, lineterminator='\n')
        totals = csv.writer(summary, lineterminator='\n')
        raw.writerow(['level', 'seed', 'map_workers', 'partitions', 'run', 'seconds', 'paid', 'shuffle', 'log'])
        totals.writerow(['level', column, 'mean_seconds', 'min_seconds', 'max_seconds', 'mean_shuffle'])
        for n in points:
            map_workers = n if args.vary_map else MAP_WORKERS
            partitions = PARTITIONS if args.vary_map else n
            times, counts = [], []
            for i in range(1, 4):
                log = out / f'{prefix}{n}-{i}.txt'
                seconds, paid, shuffle = measure(level, map_workers, partitions, log)
                raw.writerow([level, SEED, map_workers, partitions, i, seconds, paid, shuffle, log.name])
                runs.flush()
                times.append(seconds)
                counts.append(shuffle)
            mean = statistics.mean(times)
            totals.writerow([level, n, mean, min(times), max(times), statistics.mean(counts)])
            print(f'{prefix}={n}  среднее {mean:.3f} с  shuffle={counts}', flush=True)


if __name__ == '__main__':
    main()
