# SwishLog

An Android app that watches a video of you shooting hoops and counts your makes and misses. Everything runs on the phone: no account, no upload, and the app doesn't ask for internet access.

<p>
  <img src="docs/tracking.png" width="240" alt="Finding shots: a drawn court with the ball's path, and 23 shots so far">
  <img src="docs/results.png" width="240" alt="Results: 64 percent, 32 of 50 made, with every shot shown as a dot">
  <img src="docs/check.png" width="240" alt="Checking an uncertain shot, with Make and Miss buttons">
</p>

*Screenshots show the built-in sample session.*

## Status

Early version. The full flow works on a Galaxy S24 Ultra, but **it has not been tested on real basketball footage yet**, so its accuracy is unknown. In a test on that phone, it scored all 10 shots correctly in a computer-drawn video and marked 3 of them as uncertain. That shows the parts work together, not how well it does on a real court.

## How it works

1. **Mark the hoop.** You tap both edges of the rim on the first frame.
2. **Read the video.** `FrameReader` decodes about 30 frames per second and cuts out a square around the hoop. This keeps the ball larger than shrinking the whole frame would.
3. **Skip still frames.** If nothing moved, the frame isn't searched. With no ball near the rim, only every third frame is.
4. **Find the ball.** `BallFinder` runs the RF-DETR Nano model on the phone's AI chip and GPU, and `BallTracker` picks the moving object that is the right size and closest to where the ball just was.
5. **Score the shot.** `ShotDetector` waits for the ball to rise above the rim and come back down. Where it crosses the rim line decides make or miss.
6. **Check the close ones.** Uncertain shots are flagged, and you can correct any shot after watching a slow-motion replay.

### A bug worth knowing about

At the GPU's default precision, the model returned `NaN` for every score on the S24 Ultra. The first version let those through, so it appeared to track a ball while really following any movement. The app now uses full precision (FP32), stops if the model returns broken numbers, and has a test comparing GPU and CPU results. The cost is speed: about 80 ms per search on the GPU, measured with the phone in power saving mode.

### Using the AI chip

On a Snapdragon 8 Gen 3 (SM8650), the first and larger half of the model runs on the AI chip (NPU) and the second half on the GPU. That cuts a search from about 78 ms to 45 ms, with power saving on. A test checks that the CPU, GPU and AI chip find the ball in the same place.

Other phones use the GPU for everything. The first start on the AI chip takes about 30 seconds while the phone prepares the model.

## Known limits

- One camera can't measure depth, so an airball passing in front of the rim can look like a make.
- The phone must stay still for the whole video.
- It expects one shooter and one ball.
- A 22-second test video takes about 12 seconds on a Galaxy S24 Ultra with power saving on. Real videos with more movement will take longer, and so will other phones.
- The app must stay open while it works.

## Build it

You need [Android Studio](https://developer.android.com/studio), Android SDK Platform 37.1, and a phone with Android 10 or later. Open the folder in Android Studio and run the `app` configuration, or connect a phone with USB debugging on and run:

```
./gradlew installRelease
```

The release build is signed with the debug key so that it installs easily. Use your own key before publishing it. Debug builds process video much more slowly.

On Mac or Linux, run `chmod +x gradlew` first. On Windows, keep the project in a short folder path, because long paths can break the build.

## Tests

```
./gradlew testReleaseUnitTest            # scoring, tracking and screens, on your computer
./gradlew connectedReleaseAndroidTest    # the whole pipeline, on a connected phone
```

The phone tests draw their own basketball videos with known results. Gradle may uninstall the app when they finish, which deletes its saved sessions.

## Planned

- Test and tune on real footage, indoors and outdoors
- Live counting while you shoot
- Shot location chart
- Ball arc and entry angle
- Shooting form

## License

[Apache License 2.0](LICENSE). The ball-finding model is [RF-DETR](https://github.com/roboflow/rf-detr) Nano by Roboflow, in the [LiteRT version](https://huggingface.co/litert-community/RF-DETR-Nano-LiteRT) by litert-community, also under Apache 2.0. See [NOTICE](NOTICE).

The build also downloads Qualcomm's AI-chip libraries (`qnn-runtime`), which are **not open source** and are covered by [Qualcomm's own license](https://softwarecenter.qualcomm.com/api/download/software/licenses/ai_model_hub/v1/LICENSE.pdf). They aren't in this repository, but they end up inside the built app.
