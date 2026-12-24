#!/usr/bin/env bash
# Checks the simulated processor: its parts against the datasheets, and with "all" every instruction against simavr.
# Needs g++, gcc-avr and avr-libc on the build machine; for "all" also libsimavr-dev and libelf-dev.
set -euo pipefail
cd "$(dirname "$0")/../../.."; out=native/build/chips; mkdir -p "$out"; t=native/chips/test; chips=firmware/src/main/resources/chips
build() { avr-gcc -mmcu="$1" -DF_CPU=16000000UL -Os -w -o "$out/$3.elf" "$t/programs/$2.c" -lm; avr-objcopy -O binary "$out/$3.elf" "$out/$3.bin"; }
for m in atmega328p atmega2560 atmega32a; do build $m calc calc-$m; done
for p in pwm parts i2c_master i2c_slave; do build atmega328p $p $p; done
cxx=(g++ -std=c++17 -O2 -Wall -Wextra -Wno-misleading-indentation -Wno-unused-parameter)
"${cxx[@]}" $t/parts_test.cpp native/chips/avr_cpu.cpp native/chips/avr_io.cpp -o "$out/parts_test"
[ -f $t/programs/calc.txt ] && cp $t/programs/calc.txt "$out/calc.txt"
"$out/parts_test" $chips "$out"
[ "${1:-}" = all ] || exit 0
"${cxx[@]}" $t/against_simavr.cpp native/chips/avr_cpu.cpp native/chips/avr_io.cpp -o "$out/against_simavr" -lsimavr -lelf
"$out/against_simavr" $chips "${2:-1000}"
