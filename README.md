# PTP Sample App

Sample Android application demonstrating the use of [es-ptp-camera](https://github.com/ReemMousaES/es-ptp-camera) library for controlling Canon EOS and Nikon cameras via USB.

## Features

- **Live View Streaming**: Real-time camera feed with double-buffering for smooth playback
- **Photo Capture**: Remote capture with automatic image retrieval
- **Camera Detection**: Automatic USB camera connection detection
- **Image Gallery**: Displays captured photos with thumbnails

## Screenshot

<div align="center">
  <img src="docs/screenshot.jpg" width="300" alt="Sample App Screenshot">
</div>

## Requirements

- Android device with USB Host support
- USB OTG cable
- Canon EOS or Nikon camera
- Android 7.0 (API 24) or higher

## Setup

### 1. Clone the repository

```bash
git clone https://github.com/ReemMousaES/ptp-sample-app.git
cd ptp-sample-app
```

### 2. Open in Android Studio

- Open Android Studio
- Select "Open an existing Android Studio project"
- Navigate to the cloned directory and click "Open"

### 3. Build and Run

- Connect your Android device via USB
- Click "Run" in Android Studio
- Grant USB permissions when prompted

## Usage

1. **Connect Camera**: Connect your Canon EOS or Nikon camera to your Android device using a USB OTG cable
2. **Grant Permission**: Allow USB access when prompted
3. **Start Live View**: Toggle the "Live View" button to see the camera feed
4. **Capture Photo**: Press the "Capture" button to take a photo
5. **View Photos**: Captured photos appear in the gallery at the bottom

## Architecture

The app demonstrates:

- **PtpService initialization**: Setting up the PTP USB service
- **USB permission handling**: Requesting and managing USB device access
- **Live View implementation**: Double-buffering technique for smooth frame display
- **Image retrieval**: Fetching thumbnails and full images after capture
- **Camera callbacks**: Handling connection, live view, and capture events

## Key Code Sections

### Initialize PTP Service

```kotlin
ptpService = PtpService.Singleton.getInstance(this)
ptpService?.setCameraListener(object : Camera.CameraListener {
    override fun onCameraStarted(camera: Camera) {
        connectedCamera = camera
        enableButtons(true)
    }
    // ... other callbacks
})
```

### Live View with Double-Buffering

```kotlin
override fun onLiveViewData(data: LiveViewData?) {
    if (!isLiveViewActive || data == null) return
    
    data.bitmap?.let { imageView.setImageBitmap(it) }
    
    previousLiveViewData = currentLiveViewData
    currentLiveViewData = data
    camera.getLiveViewPicture(previousLiveViewData)
}
```

### Capture Photo

```kotlin
camera.capture()
```

### Retrieve Captured Image

```kotlin
override fun onObjectAdded(handle: Int, format: Int) {
    camera.retrieveImageInfo(object : Camera.RetrieveImageInfoListener {
        override fun onImageInfoRetrieved(objectHandle: Int, objectInfo: ObjectInfo?, thumbnail: Bitmap?) {
            // Display thumbnail
        }
    }, handle)
}
```

## Dependencies

This sample app uses:

- [es-ptp-camera v1.0.3](https://github.com/ReemMousaES/es-ptp-camera)
- AndroidX libraries
- Material Design Components
- Kotlin

## Troubleshooting

### Camera not detected
- Ensure USB OTG cable is properly connected
- Check if your device supports USB Host mode
- Try reconnecting the USB cable

### Live view not showing
- Make sure camera is in photo mode
- Wait a few seconds after connecting before starting live view
- Check camera LCD is showing live view

### Capture not working
- Ensure camera is not in playback mode
- Verify memory card is inserted in camera

## Related

- [es-ptp-camera Library](https://github.com/ReemMousaES/es-ptp-camera) - The main PTP camera library
- [JitPack](https://jitpack.io/#/ReemMousaES/es-ptp-camera/v1.0.3) - Library releases

## License

```
Copyright 2024 ExtremeSolution

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
```

## About

Developed by [Extreme Solution](https://extremesolution.com) - Your Digital Transformation Partner
