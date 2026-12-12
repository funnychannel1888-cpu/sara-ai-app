#!/data/data/com.termux/files/usr/bin/bash
# Termux environment setup: Java 17, Android SDK 34, Gradle 8.9, aapt2
set -e
pkg update -y
pkg install -y openjdk-17 aapt2 wget unzip
SDK=$HOME/android-sdk
mkdir -p $SDK/cmdline-tools
if [ ! -d $SDK/cmdline-tools/latest ]; then
  wget -O $TMPDIR/cmd.zip https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip
  unzip -q $TMPDIR/cmd.zip -d $SDK/cmdline-tools
  mv $SDK/cmdline-tools/cmdline-tools $SDK/cmdline-tools/latest
fi
if [ ! -d $HOME/gradle-8.9 ]; then
  wget -O $TMPDIR/g.zip https://services.gradle.org/distributions/gradle-8.9-bin.zip
  unzip -q $TMPDIR/g.zip -d $HOME
fi
JH=$PREFIX/lib/jvm/java-17-openjdk
[ -d "$JH" ] || JH=$(dirname $(dirname $(readlink -f $(which java))))
cat > $HOME/.sara_env <<EOT
export JAVA_HOME=$JH
export ANDROID_HOME=$SDK
export ANDROID_SDK_ROOT=$SDK
export PATH=\$JAVA_HOME/bin:$SDK/cmdline-tools/latest/bin:$HOME/gradle-8.9/bin:\$PATH
EOT
. $HOME/.sara_env
yes | sdkmanager --sdk_root=$SDK --licenses > /dev/null || true
sdkmanager --sdk_root=$SDK "platforms;android-34" "build-tools;34.0.0"
termux-setup-storage || true
echo "Setup done. Ab ./build.sh chalao"
