#!/usr/bin/env bash
set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
input_csv="${1:-$script_dir/../docs/top-1m.csv}"
output_txt="${2:-$script_dir/../src/main/resources/top-1m.txt}"

if [[ ! -r "$input_csv" ]]; then
  echo "Input file not readable: $input_csv" >&2
  exit 1
fi

temporary_output="$(mktemp "${output_txt}.XXXXXX")"
trap 'rm -f "$temporary_output"' ERR

cut -d',' -f2- "$input_csv" | tr -d '\r' | awk 'NF' > "$temporary_output"
mv "$temporary_output" "$output_txt"

echo "Wrote $(wc -l < "$output_txt" | tr -d ' ') sites to $output_txt"
