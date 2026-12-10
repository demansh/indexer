#!/usr/bin/env bash
set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
input_txt="${1:-$script_dir/../docs/small-sites.txt}"
output_txt="${2:-$script_dir/../data/sample-1000.txt}"
sample_size="${SAMPLE_SIZE:-1000}"
sample_seed="${SAMPLE_SEED:-17}"

for numeric_value in "$sample_size" "$sample_seed"; do
  if [[ ! "$numeric_value" =~ ^[0-9]+$ ]]; then
    echo "SAMPLE_SIZE and SAMPLE_SEED must be non-negative integers: $numeric_value" >&2
    exit 1
  fi
done

if [[ ! -r "$input_txt" ]]; then
  echo "Input file not readable: $input_txt" >&2
  exit 1
fi

mkdir -p "$(dirname "$output_txt")"
temporary_output="$(mktemp "${output_txt}.XXXXXX")"
trap 'rm -f "$temporary_output"' ERR

awk -v sample_seed="$sample_seed" -v sample_size="$sample_size" '
  BEGIN { srand(sample_seed) }
  NF {
    seen++
    if (seen <= sample_size) {
      reservoir[seen] = $1
    } else {
      slot = int(rand() * seen) + 1
      if (slot <= sample_size) reservoir[slot] = $1
    }
  }
  END {
    kept = seen < sample_size ? seen : sample_size
    for (position = 1; position <= kept; position++) print reservoir[position]
  }
' "$input_txt" > "$temporary_output"

mv "$temporary_output" "$output_txt"
echo "Wrote $(wc -l < "$output_txt" | tr -d ' ') sites to $output_txt"
