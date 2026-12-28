# SA REX (com.sa4c.sarex) v0.21.0
Offline APK analyzer. পূর্ণ পরিকল্পনা: docs/SPEC_BN.txt

Build: ZIP-এর ভেতরের সব ফাইল (.github সহ) repo-র root-এ push করুন, তারপর Actions → Build APK → Artifacts।

## Release
main-এ push করলে Releases-এ APK যাবে। এটি অস্থায়ী test key দিয়ে sign করা, তাই নতুন build ইনস্টলের আগে পুরোনোটি uninstall করুন।

terminal-emulator/ ও terminal-view/: Termux থেকে, Apache License 2.0 (https://www.apache.org/licenses/LICENSE-2.0)

app/libs/ARSCLib.jar: REAndroid/ARSCLib V1.4.0, Apache License 2.0 (source থেকে বানানো)

নিজের keystore: keytool -genkeypair -storetype PKCS12 -keystore my.p12 -alias sarex -keyalg RSA -keysize 4096 -validity 10000
dex2jar v2.4 (Apache License 2.0) ও ASM 9.5 (BSD-3-Clause): app/libs

## Plugin
/sdcard/SA-REX/plugins/ফোল্ডারে .sh ফাইল রাখুন। $1 = বাছাই করা ফাইল বা বর্তমান ফোল্ডার।
JSch (mwiede/jsch): BSD license
