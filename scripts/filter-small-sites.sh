#!/usr/bin/env bash
set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
input_txt="${1:-$script_dir/../src/main/resources/top-1m.txt}"
output_txt="${2:-$script_dir/../docs/small-sites.txt}"
top_sites_to_skip="${TOP_SITES_TO_SKIP:-50000}"
pattern_files=("$script_dir/filters/big-sites.regex" "$script_dir/filters/wikis.regex")

if [[ ! "$top_sites_to_skip" =~ ^[0-9]+$ ]]; then
  echo "TOP_SITES_TO_SKIP must be a non-negative integer: $top_sites_to_skip" >&2
  exit 1
fi

for required_file in "$input_txt" "${pattern_files[@]}"; do
  if [[ ! -r "$required_file" ]]; then
    echo "File not readable: $required_file" >&2
    exit 1
  fi
done

temporary_output="$(mktemp "${output_txt}.XXXXXX")"
trap 'rm -f "$temporary_output"' ERR

cat "${pattern_files[@]}" | awk -v top_sites_to_skip="$top_sites_to_skip" \
  -v input_txt="$input_txt" -v stats_file=/dev/stderr '
  NF { patterns = patterns (patterns == "" ? "" : "|") $1 }
  END {
    if (patterns == "") {
      print "No exclusion patterns loaded" > stats_file
      exit 1
    }
    excluded_domain = "(^|\\.)([a-z0-9-]*-)?(" patterns ")(\\.|$)"
    while ((getline domain < input_txt) > 0) {
      rank++
      domain = tolower(domain)
      gsub(/[[:space:]]/, "", domain)
      if (domain == "") continue
      if (rank <= top_sites_to_skip) { skipped_by_rank++; continue }
      if (domain ~ excluded_domain) { skipped_by_pattern++; continue }
      if (domain in seen) continue
      seen[domain] = 1
      kept++
      print domain
    }
    close(input_txt)
    printf "Skipped by rank: %d, skipped by pattern: %d, kept: %d\n", \
      skipped_by_rank, skipped_by_pattern, kept > stats_file
  }
' > "$temporary_output"

mv "$temporary_output" "$output_txt"
echo "Wrote $output_txt"
