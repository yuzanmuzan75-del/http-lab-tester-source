# HTTP Lab Tester

Aplikasi Android pribadi untuk pengujian manual target milik sendiri / target
bounty yang diizinkan: Request Builder (curl/Postman-like), Repeater +
History, Web Inspector (DevTools-lite), dan Lab Login Defense offline.

Aturan aman: pengujian manual satu request sekali kirim saja. Tidak ada
brute-force automation, credential stuffing, scanner/flooding, bypass
temp-mail, MITM aplikasi lain, root, atau trik VPN.

Package: `com.muse.httplab` — v1.0.0 (versionCode 1)
Build: GitHub Actions, `./gradlew assembleDebug` di folder `android/`.
