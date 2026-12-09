#!/usr/bin/env bash
set -euo pipefail

usage() {
  cat <<'EOF'
Запуск: bash load-test.sh [all|virtual|pool] [параметры]

  all      Виртуальные потоки и фиксированные пулы (по умолчанию)
  virtual  Только виртуальные потоки
  pool     Только фиксированные пулы

  --rate N          Одна частота, поисков/с
  --sweep N,N,...   Несколько частот (по умолчанию 25,50,75,100,150,200)
  --pool N,N,...    Размеры фиксированного пула (по умолчанию 100,200)
  --seconds N       Время замера на частоту, с (по умолчанию 20)
  --warmup N        Время прогрева на частоту, с (по умолчанию 5)
  --port N          Порт мока (по умолчанию 7700)
  --output-dir DIR  Корневой каталог для virtual/ и fixed/ (по умолчанию lab3/data/stage2)
  -h, --help        Показать справку

Нужны JDK 21+ и запущенный мок (bash run-mock.sh).

  bash load-test.sh virtual --rate 25
  bash load-test.sh pool --sweep 25,50,75 --pool 200
  bash load-test.sh all --sweep 25,35,50 --pool 100,200 --seconds 10 --warmup 2
EOF
}

usage_error() {
  printf 'Ошибка: %s\n' "$1" >&2
  usage >&2
  exit 2
}

script_dir=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
mode=all
case "${1-}" in
  all|virtual|pool) mode=$1; shift ;;
esac

rate_option=
rates=25,50,75,100,150,200
pools=100,200
seconds=20
warmup=5
port=7700
output_dir="$script_dir/../data/stage2"

while [ "$#" -gt 0 ]; do
  case "$1" in
    -h|--help) usage; exit 0 ;;
    --rate|--sweep|--pool|--seconds|--warmup|--port|--output-dir) ;;
    *) usage_error "Неизвестный аргумент $1." ;;
  esac
  [[ "$#" -ge 2 && -n "$2" && "$2" != --* ]] || usage_error "Для $1 нужно значение."
  case "$1" in
    --rate|--sweep)
      [ -z "$rate_option" ] || usage_error 'Укажи одну опцию частоты: --rate или --sweep.'
      rate_option=$1
      rates=$2
      ;;
    --pool)
      [ "$mode" != virtual ] || usage_error '--pool доступен в режимах pool и all.'
      pools=$2
      ;;
    --seconds) seconds=$2 ;;
    --warmup) warmup=$2 ;;
    --port) port=$2 ;;
    --output-dir) output_dir=$2 ;;
  esac
  shift 2
done

rate_option=${rate_option:---sweep}
decimal='[0-9]+([.][0-9]+)?'
rate_pattern="^${decimal}(,${decimal})*$"
decimal_pattern="^${decimal}$"
[[ "$rates" =~ $rate_pattern ]] || usage_error 'Частоты должны быть числами через запятую.'
if [[ "$rate_option" == --rate && "$rates" == *,* ]]; then
  usage_error '--rate принимает одну частоту. Для списка используй --sweep.'
fi
awk -v rates="$rates" 'BEGIN {
  n = split(rates, values, ",")
  for (i = 1; i <= n; i++) if (values[i] <= 0 || values[i] > 1000000000) exit 1
}' || usage_error 'Частота должна быть положительной и не больше 1 000 000 000.'
[[ "$seconds" =~ $decimal_pattern && "$seconds" =~ [1-9] ]] || usage_error '--seconds должен быть больше нуля.'
[[ "$warmup" =~ $decimal_pattern ]] || usage_error '--warmup должен быть неотрицательным числом.'
[[ "$port" =~ ^[1-9][0-9]{0,4}$ ]] && (( port <= 65535 )) || usage_error 'Порт должен быть от 1 до 65535.'

pool_pattern='^[1-9][0-9]*(,[1-9][0-9]*)*$'
[[ "$pools" =~ $pool_pattern ]] || usage_error '--pool принимает положительные целые числа через запятую.'
awk -v pools="$pools" 'BEGIN {
  n = split(pools, values, ",")
  for (i = 1; i <= n; i++) if (values[i] > 2147483647 || seen[values[i]]++) exit 1
}' || usage_error 'Размеры пула должны помещаться в int и не повторяться.'
IFS=, read -r -a pool_sizes <<< "$pools"

tag=$(date +%Y-%m-%d-%H-%M-%S)
bash "$script_dir/build.sh"
mkdir -p -- "$output_dir/virtual" "$output_dir/fixed"
output_dir=$(cd -- "$output_dir" && pwd)
printf 'Каталог результатов: %s\n' "$output_dir"

harness_args=("$rate_option" "$rates" --seconds "$seconds" --warmup "$warmup" --port "$port")

run_series() {
  local impl=$1 log_file="$output_dir/$2"
  shift 2
  if ! (set -C; : > "$log_file"); then
    printf 'Не удалось создать новый лог %s\n' "$log_file" >&2
    return 1
  fi
  printf '\nЗамер %s → %s\n' "$impl" "$log_file"
  bash "$script_dir/run.sh" --impl "$impl" "${harness_args[@]}" "$@" 2>&1 \
    | tee -a "$log_file"
}

if [ "$mode" != pool ]; then
  run_series lab3.stage2.VirtualThreadAggregator "virtual/virtual-$tag.txt"
fi
if [ "$mode" != virtual ]; then
  for size in "${pool_sizes[@]}"; do
    run_series lab3.stage2.BlockingPoolAggregator "fixed/pool-$size-t-$tag.txt" --opt "pool=$size"
  done
fi
