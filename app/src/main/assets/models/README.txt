OPTIONAL: bundle a speech model inside the app
=============================================

You normally don't need this - the app can download the model itself
(Settings > Speech-to-text > Download).

If you want the model built into the APK instead (works with no internet at all):

1. Download  https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip
2. Unzip it.
3. Rename the unzipped folder "vosk-model-small-en-us-0.15" to "en-us"
   and put it here, so that this file exists:

      app/src/main/assets/models/en-us/am/final.mdl

   (For Indian English use vosk-model-small-en-in-0.4.zip and name the folder "en-in".)
4. Build and install again. On first use the app copies the model out of the APK.
