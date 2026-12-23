#!/bin/bash
# Checks the download counter (Tools/count_downloads.py).
set -euo pipefail
python3 "$(dirname "$0")/check.py"
