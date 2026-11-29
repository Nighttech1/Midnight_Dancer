# Status

Catalog source accepted by independent review. The Android catalog candidate is 1209583. The signed 1.0.4 (18) candidate with the Flutter library migration is 913b47d on fix/android-store-library-upgrade. Current iOS app source is 1cc7e13 plus test-only fixes on beta/ios-android-parity.

## Android

- 178 automated tests passed for the catalog wave. A disposable Android emulator confirmed element deletion and cancel, persistent removal, import and in-editor save, and resumed playback after actual screen sleep/wake when still playing. Manual pause retains position. The paused thumbnail can be black until Play on this emulator.
- The Android migration branch compiled debug, release and native fixture test APKs. 123 core-data and 51 choreography unit tests are green; native fixture APK compiled but was not independently run.
- In a fresh disposable Android emulator, the exact signed RuStore APK 1.0.2 (17) accepted in-place update to the signed 1.0.4 (18) candidate. Package ownership and original JSON, MP4 and WAV hashes were preserved. On first launch, Room and Vault contain the expected items, including two references to the same video, the music range starting at 1 second and 0.75x speed. DataStore preserves language, consent and reminder configuration. The same Vault SHA-256 was observed after a second launch. The OS notification scheduler was not tested.
- Latest APK SHA256 is 9ADDFFCD745FC659DAA521663E2CB863831EAEDB7B17B213EF48B12F0291355C. It uses the same release signing certificate as the local RuStore 1.0.2 (17) APK. RuStore Console requests VK ID sign-in and no moderation request was sent.

## iOS

- [Signed App Store Connect 1.0.4 (23)](https://codemagic.io/app/69da4fab6ca45d8302fb5731/build/6b0bf462b4574954d50ce1b4) uploaded successfully. Apple processing is VALID and the build is APP_STORE_ELIGIBLE. TestFlight requires export compliance. Version 1.0.4 was created in App Store Connect as a manual-release draft and build 23 is attached. The Russian and English release notes were updated and verified. Review contact fields and inherited iPhone/iPad screenshot sets are present. IPA SHA256 is 436364d6251e8cdf76a69aea78e31e3ab3f9f0b7c5552923b42c3292ed8da837.
- [Initial simulator job](https://codemagic.io/app/69da4fab6ca45d8302fb5731/build/6b0bf39624cf463bfb9875e1) passed two other UI tests and seven archive tests. The extended Photos test imported and reopened the persisted video, then failed before playback when the harness scrolled its Play button offscreen.
- [Targeted simulator retry](https://codemagic.io/app/69da4fab6ca45d8302fb5731/build/6b0bf78424cf463bfb9888cd) made the Play button reachable and reproduced new import/restart, then XCTest did not report background after Home. [Separate deletion and Settings foreground retry](https://codemagic.io/app/69da4fab6ca45d8302fb5731/build/6b0bfe4424cf463bfb98ab8b) is still running. No physical iPhone or old-store upgrade check was run.
- App Store live version remains 1.0.3 (19). There has been no Apple App Review submission or external TestFlight distribution.
