# Quiet Signal §7 screen fixture matrix

The existing screenshot test class contains **67 product screen/state fixtures**. Each fixture is captured in **light and dark, at 100% and 200% font scale**: 268 product images. The Phase 1 side-by-side review fixture is additional, so the workflow expects at least 268 images and normally generates 272. Files are named `<fixture>--<light|dark>--<100|200>pct.png` and attached to the Screens build.

The test fixtures are in `android/app/src/test/java/org/maun/messenger/screens/ScreensTest.kt`. The following maps the existing states to the nine screen groups; it does not invent missing capabilities or alter security copy.

## 1. Chat main (8)

`chat`, `chatDark`, `chatStuck`, `messageRequest`, `chatOnATablet`, `chatAfterAMove`, `chatReplying`, `chatWithReactions`.

## 2. Home / contacts (8)

`home`, `homeDark`, `homeNeedingAttention`, `homeEmpty`, `contact`, `contactTicked`, `contactChecked`, `profile`.

## 3. Calls (8)

`callIncoming`, `callActive`, `callIncomingVideo`, `callIncomingVerified`, `callActiveVerifiedDark`, `callOutgoing`, `callWithHeadset`, `callEnded`.

## 4. Attachments / location / voice (7)

`chatWithFiles`, `chatWithFilesDark`, `locationCards`, `locationCardsDark`, `chatWithVoice`, `chatWithVoiceDark`, `recording`.

## 5. Settings (7)

`settings`, `settingsDark`, `narrowSettings`, `settingsOnATallScreen`, `settingsAbout`, `settingsSoundsSilent`, `settingsSoundsPhone`.

## 6. Updates (7)

`updateUpToDate`, `updateAvailable`, `updateDownloading`, `updateReady`, `updateInstalling`, `updateOffline`, `settingsWithAnUpdate`.

## 7. Onboarding (9)

`login`, `loginCode`, `loginCodeWrong`, `loginUsername`, `loginExistingAccount`, `loginWithoutABackup`, `permissionsSetup`, `settingUpFailed`, `narrowLogin`.

## 8. Selection / forward (6)

`selectionBar`, `chatSelecting`, `chatSelectingMany`, `forwardPicker`, `narrowSelection`, `narrowSelectionMany`.

## 9. Account status (7)

`pending`, `myCodeWithUsername`, `banned`, `signedOut`, `locked`, `verification`, `verificationChecked`.

## Count and coverage note

These groups total 67 unique existing product fixtures. They are the repository's implementation of the requested 67 screen/state coverage; the attached §7 text names the nine group treatments but does not provide a numbered 67-screen inventory. `quietSignalLightDark200Review` is a non-product, extra review fixture. Wide/narrow, request, selected, error, file/location/voice, verification, update, and account states are represented in the fixture names above.
