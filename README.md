# CalcYou 0.1.0 Lite
**Darumen / dmlabs**. Scientific calculator and currency converter based on Calculator M3
by Gergely Vagujhelyi and contributors (upstream revision 2d99226bc5eda40c3a92eae8cd6f7c25ec30d6a7).
This separate lightweight edition retains calculator, history, adaptive Material 3/Monet theme,
new icon, motion effects, and currency conversion; AI scanning, translator, model downloads
and OAuth are intentionally not included. Android 8.0 or later.
The currency feature fetches a single daily USD-based table from [ExchangeRate-API](https://www.exchangerate-api.com).
Amounts and pairs stay on device. After one successful fetch, the last validated table remains available offline.

## Build
JDK 17, Android SDK 36, approved Gradle wrapper; set ANDROID_HOME or a local.properties
sdk.dir according to your installation. Then run `gradlew.bat assembleRelease testReleaseUnitTest`
(Unix: `./gradlew`). The resulting APK is minified/resource-shrunk and unsigned; sign using
your own Android release certificate. Build does not require native compiler, NDK, or camera.
Tests for the calculator, amounts, formatting, motion policy and rate repository are included.
No private signing keys are included or required to build this source.

## License
GNU GPL v3, see LICENSE and app/src/main/assets/COPYING.txt / NOTICE.txt.
Original upstream copyrights and contributors are credited above; verbatim original third-party
notices remain in assets/licenses. See original repository for upstream history:
https://github.com/gergelyvagujhelyi/CalculatorM3.
