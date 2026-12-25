# BENCH

One offline Android app for an electronics project: draw the circuit, simulate it, build it on a 3D breadboard, program its microcontroller and turn it into a circuit board. Made first for the Xiaomi Pad 7.

Schematic, simulation, breadboard, Arduino and circuit board work. Importing from LTspice and KiCad, calculators and learning tools come next.

- How to use it: [docs/GUIDE.md](docs/GUIDE.md)
- What to try on the tablet: [docs/HAND_TEST.md](docs/HAND_TEST.md)
- Every part and how well it is tested: [PARTS.md](PARTS.md)
- State of the work, choices made, plan: [PROGRESS.md](PROGRESS.md), [DECISIONS.md](DECISIONS.md), [PLAN.md](PLAN.md)
- Licences: [THIRD_PARTY.md](THIRD_PARTY.md)

## Build on Linux Mint

Once, to install the tools (about 6 GB):

```bash
sudo apt update
sudo apt install openjdk-21-jdk build-essential cmake curl unzip git python3 libtool automake autoconf bison flex adb

mkdir -p ~/Android/Sdk/cmdline-tools
# Download "Command line tools only" for Linux from https://developer.android.com/studio#command-line-tools-only, then:
unzip ~/Downloads/commandlinetools-linux-*_latest.zip -d ~/Android/Sdk/cmdline-tools
mv ~/Android/Sdk/cmdline-tools/cmdline-tools ~/Android/Sdk/cmdline-tools/latest
echo 'export ANDROID_HOME=$HOME/Android/Sdk' >> ~/.bashrc && source ~/.bashrc
yes | $ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager --licenses
$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager "platform-tools" "platforms;android-37.1" "build-tools;36.0.0" "ndk;28.2.13676358" "cmake;3.22.1"
```

In the project folder, once, to build the simulation engine (a few minutes each):

```bash
native/build-ngspice.sh linux     # for the tests on the laptop
native/build-ngspice.sh arm64     # for the tablet
```

Then, whenever the code changes:

```bash
./gradlew test                    # every test, with the real simulator
scripts/sign-release.sh           # makes build/bench.apk
```

**Back up the signing key.** The script keeps it in `~/.bench-signing`. Android only installs an update that is signed with the same key, so without it you would have to uninstall BENCH, which deletes your projects. Never commit that folder.

## Install on the tablet

Copy `build/bench.apk` to the tablet and open it, or use USB:

1. Settings > About tablet: tap the HyperOS version seven times.
2. Settings > Additional settings > Developer options: switch on USB debugging and Install via USB. The names can differ a little between HyperOS versions.
3. Connect the cable, accept the question on the tablet, then run:

```bash
adb install -r build/bench.apk
```
