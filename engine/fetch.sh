#!/bin/sh
set -eu
cd "$(dirname "$0")"
if [ ! -d upstream/.git ]; then
    git clone --no-checkout https://github.com/Cyberdrop-DL/cyberdrop-dl.git upstream
fi
git -C upstream fetch origin --tags
git -C upstream checkout --detach "$(cat revision)"
git -C upstream submodule update --init --recursive
python3.14 prepare.py
