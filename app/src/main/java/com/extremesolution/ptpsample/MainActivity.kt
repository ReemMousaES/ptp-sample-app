package com.extremesolution.ptpsample

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.util.Log
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import android.widget.ToggleButton
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.content.Intent
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import androidx.recyclerview.widget.GridLayoutManager
import com.extremesolution.esptpcamera.Camera
import com.extremesolution.esptpcamera.Camera.CameraListener
import com.extremesolution.esptpcamera.Camera.RetrieveImageInfoListener
import com.extremesolution.esptpcamera.Camera.RetrieveImageListener
import com.extremesolution.esptpcamera.EosCamera
import com.extremesolution.esptpcamera.PtpService
import com.extremesolution.esptpcamera.model.LiveViewData
import com.extremesolution.esptpcamera.model.ObjectInfo

class MainActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "PTPSampleApp"
        private const val ACTION_USB_PERMISSION = "com.extremesolution.ptpsample.USB_PERMISSION"
        private const val REQUEST_USB_PERMISSION = 1001
    }

    private var ptpService: PtpService? = null
    private var connectedCamera: Camera? = null
    private var usbManager: UsbManager? = null
    private val handler = Handler()
    
    // Live view handler
    private var liveViewSurface: SurfaceView? = null
    private var liveViewImage: ImageView? = null
    private var isLiveViewActive = false
    private var isToggleListenerEnabled = true
    
    // Double-buffering for live view
    private var currentLiveViewData: LiveViewData? = null
    private var previousLiveViewData: LiveViewData? = null
    
    // USB permission handling
    private lateinit var usbPermissionReceiver: BroadcastReceiver

    private lateinit var statusText: TextView
    private lateinit var captureButton: Button
    private lateinit var liveViewToggle: ToggleButton
    private lateinit var photosRecyclerView: RecyclerView
    private lateinit var photoAdapter: PhotoAdapter
    
    private var capturedPhotos = mutableListOf<CapturedPhoto>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        usbManager = getSystemService(USB_SERVICE) as UsbManager
        statusText = findViewById(R.id.statusText)
        captureButton = findViewById(R.id.captureButton)
        liveViewToggle = findViewById(R.id.liveViewToggle)
        liveViewSurface = findViewById(R.id.liveViewSurface)
        liveViewImage = findViewById(R.id.liveViewImage)
        photosRecyclerView = findViewById(R.id.photosRecyclerView)
        
        setupRecyclerView()
        setupLiveViewSurface()
        setupUsbPermissionReceiver()
        setupButtons()
        initPTPService()
    }

    private fun setupButtons() {
        captureButton.isEnabled = false
        liveViewToggle.isEnabled = false

        captureButton.setOnClickListener {
            capturePhoto()
        }
        
        liveViewToggle.setOnCheckedChangeListener { _, isChecked ->
            if (!isToggleListenerEnabled) return@setOnCheckedChangeListener
            
            if (isChecked) {
                startLiveView()
            } else {
                stopLiveView()
            }
        }
    }

    private fun setupRecyclerView() {
        photoAdapter = PhotoAdapter(capturedPhotos) { photo ->
            // Handle photo click - could show full screen image
            Toast.makeText(this, "Clicked: ${photo.filename}", Toast.LENGTH_SHORT).show()
        }
        
        photosRecyclerView.apply {
            layoutManager = GridLayoutManager(this@MainActivity, 3)
            adapter = photoAdapter
        }
    }

    private fun setupUsbPermissionReceiver() {
        usbPermissionReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (ACTION_USB_PERMISSION == intent?.action) {
                    synchronized(this) {
                        val device: UsbDevice? = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                        if (device != null && intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
                            // Permission granted
                            updateStatus("USB permission granted for ${device.deviceName}")
                            Log.d(TAG, "USB permission granted for ${device.deviceName}")
                            
                            // Initialize PTP service now that we have permission
                            ptpService?.initialize(this@MainActivity, this@MainActivity.intent, true)
                        } else {
                            // Permission denied
                            updateStatus("USB permission denied for ${device?.deviceName}")
                            Log.w(TAG, "USB permission denied for ${device?.deviceName}")
                            Toast.makeText(this@MainActivity, "USB permission required to use camera", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        }
        
        // Register the receiver with proper export flag for Android 14+
        val filter = IntentFilter(ACTION_USB_PERMISSION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            registerReceiver(usbPermissionReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(usbPermissionReceiver, filter)
        }
    }

    private fun setupLiveViewSurface() {
        liveViewSurface?.holder?.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                Log.d(TAG, "Live view surface created")
                // If camera is already connected and live view was active, restart it
                connectedCamera?.let { camera ->
                    if (isLiveViewActive && camera.isLiveViewOpen) {
                        startLiveViewInternal()
                    }
                }
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                Log.d(TAG, "Live view surface changed: ${width}x${height}")
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                Log.d(TAG, "Live view surface destroyed")
                // Stop live view if running
                if (isLiveViewActive && connectedCamera?.isLiveViewOpen == true) {
                    stopLiveViewInternal()
                }
            }
        })
    }

    private fun initPTPService() {
        updateStatus("Waiting for USB permission...")

        ptpService = PtpService.Singleton.getInstance(this)
        ptpService?.setCameraListener(object : CameraListener {
            override fun onCameraStarted(camera: Camera) {
                connectedCamera = camera
                runOnUiThread {
                    updateStatus("Camera connected: ${camera.deviceName}")
                    enableButtons(true)
                    Log.d(TAG, "Camera connected: ${camera.deviceName}")
                    
                    if (camera is EosCamera) {
                        updateStatus("Canon EOS camera connected!")
                        
                        // Initialize live view if supported (similar to DslrFragment)
                        if (camera.isLiveViewSupported) {
                            liveViewToggle.isEnabled = true
                            Log.d(TAG, "Live view is supported")
                            
                            // Auto-start live view after a short delay
                            handler.postDelayed({
                                if (connectedCamera == camera) {
                                    startLiveView()
                                }
                            }, 1000) // Delay to ensure everything is ready
                        } else {
                            liveViewToggle.isEnabled = false
                            Log.d(TAG, "Live view not supported")
                        }
                    }
                }
            }

            override fun onCameraStopped(camera: Camera) {
                connectedCamera = null
                runOnUiThread {
                    updateStatus("Camera disconnected")
                    enableButtons(false)
                    Log.d(TAG, "Camera disconnected")
                }
            }

            override fun onNoCameraFound() {
                runOnUiThread {
                    updateStatus("No camera found")
                    Log.d(TAG, "No camera found")
                }
            }

            override fun onCameraFound(device: android.hardware.usb.UsbDevice) {
                runOnUiThread {
                    updateStatus("Camera found: ${device.deviceName}")
                    Log.d(TAG, "Camera found: ${device.deviceName}")
                }
            }

            override fun onError(message: String) {
                runOnUiThread {
                    updateStatus("Error: $message")
                    Toast.makeText(this@MainActivity, "Error: $message", Toast.LENGTH_SHORT).show()
                    Log.e(TAG, "PTP Error: $message")
                }
            }

            override fun onPropertyChanged(property: Int, value: Int) {
                Log.d(TAG, "Property changed: $property = $value")
            }

            override fun onPropertyStateChanged(property: Int, enabled: Boolean) {
                Log.d(TAG, "Property state changed: $property = $enabled")
            }

            override fun onPropertyDescChanged(property: Int, values: IntArray) {
                Log.d(TAG, "Property desc changed: $property")
            }

            override fun onLiveViewStarted() {
                runOnUiThread {
                    updateStatus("Live view started")
                    Log.d(TAG, "Live view started")
                    isLiveViewActive = true
                    liveViewToggle.isEnabled = false
                    liveViewToggle.isEnabled = true
                    
                    // Reset buffers and start polling for frames
                    currentLiveViewData = null
                    previousLiveViewData = null
                    
                    // Start polling for live view frames
                    connectedCamera?.let { camera ->
                        if (camera is EosCamera) {
                            camera.getLiveViewPicture(null)
                        }
                    }
                }
            }

            override fun onLiveViewData(data: LiveViewData?) {
                // Don't process if live view is not active
                if (!isLiveViewActive) {
                    return
                }
                
                Log.d(TAG, "Live view data received: ${data?.bitmap}")
                
                // Check for null data
                if (data == null) {
                    // Request next frame with reusable buffer
                    connectedCamera?.let { camera ->
                        if (camera is EosCamera && isLiveViewActive) {
                            camera.getLiveViewPicture(previousLiveViewData)
                        }
                    }
                    return
                }
                
                // Display the live view frame
                data.bitmap?.let { bitmap ->
                    runOnUiThread {
                        liveViewImage?.setImageBitmap(bitmap)
                    }
                }
                
                // Double-buffering: swap frames and request next
                previousLiveViewData = currentLiveViewData
                currentLiveViewData = data
                
                // Request the next frame with the older buffer for reuse
                connectedCamera?.let { camera ->
                    if (camera is EosCamera && isLiveViewActive) {
                        camera.getLiveViewPicture(previousLiveViewData)
                    }
                }
            }

            override fun onLiveViewStopped() {
                runOnUiThread {
                    updateStatus("Live view stopped")
                    Log.d(TAG, "Live view stopped")
                    isLiveViewActive = false
                    
                    // Temporarily disable listener to prevent recursive call
                    isToggleListenerEnabled = false
                    liveViewToggle.isChecked = false
                    isToggleListenerEnabled = true
                    
                    liveViewToggle.isEnabled = true
                    
                    // Clear the live view image
                    liveViewImage?.setImageDrawable(null)
                }
            }

            override fun onCapturedPictureReceived(
                objectHandle: Int,
                filename: String?,
                thumbnail: android.graphics.Bitmap?,
                bitmap: android.graphics.Bitmap?,
                orientation: Int
            ) {
                runOnUiThread {
                    Log.d(TAG, "Picture captured: $filename, thumbnail: $thumbnail, bitmap: $bitmap")
                    updateStatus("Picture captured: $filename")
                    Toast.makeText(this@MainActivity, "Picture captured!", Toast.LENGTH_SHORT).show()
                    
                    // Add photo to the list
                    val photo = CapturedPhoto(
                        id = objectHandle.toString(),
                        filename = filename,
                        thumbnail = thumbnail,
                        fullImage = bitmap
                    )
                    
                    capturedPhotos.add(photo) // Add to end
                    val position = capturedPhotos.size - 1
                    photoAdapter.notifyItemInserted(position)
                    
                    // Scroll to end to show new photo
                    photosRecyclerView.scrollToPosition(position)
                }
            }

            override fun onPictureRetrievalFailed(objectHandle: Int, reason: String) {
                Log.e(TAG, "Picture retrieval failed: $reason")
            }

            override fun onBulbStarted() {
                runOnUiThread {
                    updateStatus("Bulb started")
                    Log.d(TAG, "Bulb started")
                }
            }

            override fun onBulbStopped() {
                runOnUiThread {
                    updateStatus("Bulb stopped")
                    Toast.makeText(this@MainActivity, "Bulb exposure complete!", Toast.LENGTH_SHORT).show()
                    Log.d(TAG, "Bulb stopped")
                }
            }

            override fun onObjectAdded(handle: Int, format: Int) {
                Log.d(TAG, "Object added: handle=$handle, format=$format")
                
                val camera = connectedCamera ?: return
                
                // Retrieve the image info (thumbnail) for this object
                camera.retrieveImageInfo(object : RetrieveImageInfoListener {
                    override fun onImageInfoRetrieved(
                        objectHandle: Int,
                        objectInfo: ObjectInfo?,
                        thumbnail: android.graphics.Bitmap?
                    ) {
                        Log.d(TAG, "Image info retrieved: handle=$objectHandle, filename=${objectInfo?.filename}, thumbnail=$thumbnail")
                        
                        runOnUiThread {
                            val photo = CapturedPhoto(
                                id = objectHandle.toString(),
                                filename = objectInfo?.filename,
                                thumbnail = thumbnail,
                                fullImage = null
                            )
                            
                            capturedPhotos.add(photo)
                            val position = capturedPhotos.size - 1
                            photoAdapter.notifyItemInserted(position)
                            photosRecyclerView.scrollToPosition(position)
                            
                            updateStatus("Photo received: ${objectInfo?.filename}")
                        }
                        
                        // Also retrieve the full image
                        camera.retrieveImage(object : RetrieveImageListener {
                            override fun onImageRetrieved(
                                objHandle: Int,
                                image: android.graphics.Bitmap?,
                                objectOrientation: Int
                            ) {
                                Log.d(TAG, "Full image retrieved: handle=$objHandle, bitmap=$image")
                                
                                runOnUiThread {
                                    // Update the existing photo with the full image
                                    val index = capturedPhotos.indexOfFirst { it.id == objHandle.toString() }
                                    if (index >= 0) {
                                        capturedPhotos[index] = capturedPhotos[index].copy(fullImage = image)
                                        photoAdapter.notifyItemChanged(index)
                                    }
                                }
                            }
                        }, objectHandle)
                    }
                }, handle)
            }
        })

        // Don't initialize here - wait for USB permission in checkUsbPermissionAndInitialize()
        // ptpService?.initialize(this, intent, true)
    }

    private fun capturePhoto() {
        val camera = connectedCamera ?: run {
            Log.e(TAG, "capturePhoto: no camera connected")
            return
        }
        
        // Verify USB permission before operation
        if (!checkUsbPermissionBeforeOperation()) {
            updateStatus("USB permission required")
            return
        }

        Log.d(TAG, "capturePhoto: sending capture command, isLiveViewActive=$isLiveViewActive")
        updateStatus("Capturing photo...")
        
        // Temporarily pause live view polling during capture
        val wasLiveViewActive = isLiveViewActive
        if (wasLiveViewActive) {
            isLiveViewActive = false
        }
        
        try {
            camera.capture()
            updateStatus("Capture command sent!")
            Log.d(TAG, "capturePhoto: capture command sent successfully")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to capture photo", e)
            updateStatus("Capture failed: ${e.message}")
            handleUsbError(e)
        }
        
        // Resume live view polling after a delay to allow capture to complete
        if (wasLiveViewActive) {
            handler.postDelayed({
                if (connectedCamera != null) {
                    isLiveViewActive = true
                    currentLiveViewData = null
                    previousLiveViewData = null
                    (connectedCamera as? EosCamera)?.getLiveViewPicture(null)
                    Log.d(TAG, "capturePhoto: resumed live view polling")
                }
            }, 2000)
        }
    }

    private fun startLiveView() {
        val camera = connectedCamera

        when (camera) {
            is EosCamera -> {
                updateStatus("Starting live view (EOS)...")
                startLiveViewInternal()
            }
            else -> {
                Toast.makeText(this, "Live view not supported on this camera", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun startLiveViewInternal() {
        val camera = connectedCamera as? EosCamera ?: return
        
        // Verify USB permission before operation
        if (!checkUsbPermissionBeforeOperation()) {
            updateStatus("USB permission required for live view")
            return
        }
        
        try {
            // Show the ImageView for live view
            runOnUiThread {
                liveViewImage?.visibility = android.view.View.VISIBLE
            }
            
            // Reset buffers and set flag
            currentLiveViewData = null
            previousLiveViewData = null
            isLiveViewActive = true
            
            // Start live view
            camera.setLiveView(true)
            
            updateStatus("Live view started")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start live view", e)
            isLiveViewActive = false
            updateStatus("Failed to start live view: ${e.message}")
            handleUsbError(e)
        }
    }

    private fun stopLiveView() {
        val camera = connectedCamera

        when (camera) {
            is EosCamera -> {
                stopLiveViewInternal()
            }
            else -> {
                Toast.makeText(this, "Live view not supported on this camera", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun stopLiveViewInternal() {
        val camera = connectedCamera as? EosCamera ?: return
        
        // Verify USB permission before operation
        if (!checkUsbPermissionBeforeOperation()) {
            updateStatus("USB permission lost")
            isLiveViewActive = false
            return
        }
        
        try {
            // Stop live view flag first to prevent processing more frames
            isLiveViewActive = false
            
            // Reset buffers
            currentLiveViewData = null
            previousLiveViewData = null
            
            camera.setLiveView(false)
            
            // Hide the ImageView
            runOnUiThread {
                liveViewImage?.visibility = android.view.View.GONE
            }
            
            updateStatus("Live view stopped")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to stop live view", e)
            updateStatus("Failed to stop live view: ${e.message}")
            handleUsbError(e)
        }
    }

    private fun updateStatus(message: String) {
        statusText.text = message
    }

    private fun enableButtons(enabled: Boolean) {
        captureButton.isEnabled = enabled
        liveViewToggle.isEnabled = enabled
    }

    override fun onDestroy() {
        super.onDestroy()
        ptpService?.shutdown()
        
        // Unregister USB permission receiver
        try {
            unregisterReceiver(usbPermissionReceiver)
        } catch (e: IllegalArgumentException) {
            // Receiver was not registered or already unregistered
            Log.w(TAG, "Failed to unregister USB permission receiver: ${e.message}")
        }
    }

    override fun onResume() {
        super.onResume()
        checkUsbPermissionAndInitialize()
        
        // Resume live view if it was active
        val camera = connectedCamera
        if (camera != null && isLiveViewActive && camera.isLiveViewOpen) {
            Log.d(TAG, "Resuming live view")
            // The PTP library should handle resuming live view automatically
        }
    }

    override fun onPause() {
        super.onPause()
        // Handle pause if needed
        Log.d(TAG, "MainActivity paused")
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        // Handle USB device attachment
        if (intent != null) {
            handleUsbIntent(intent)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        // Handle permission results if needed
    }

    private fun checkUsbPermissionAndInitialize() {
        val usbManager = usbManager ?: return
        
        // Check if any USB devices are connected
        val deviceList = usbManager.deviceList.values
        var ptpDeviceFound: UsbDevice? = null
        
        for (device in deviceList) {
            if (isPtpDevice(device)) {
                ptpDeviceFound = device
                break
            }
        }
        
        if (ptpDeviceFound == null) {
            updateStatus("No PTP device found")
            Log.d(TAG, "No PTP device found")
            return
        }
        
        // Check if we have permission for the PTP device
        if (usbManager.hasPermission(ptpDeviceFound)) {
            updateStatus("PTP device found and has permission: ${ptpDeviceFound.deviceName}")
            Log.d(TAG, "PTP device found and has permission: ${ptpDeviceFound.deviceName}")
            
            // Initialize PTP service if we have permission and it's not already initialized
            if (connectedCamera == null) {
                ptpService?.initialize(this, intent, true)
            }
        } else {
            updateStatus("Requesting USB permission for ${ptpDeviceFound.deviceName}")
            Log.d(TAG, "Requesting USB permission for ${ptpDeviceFound.deviceName}")
            requestUsbPermission(ptpDeviceFound)
        }
    }

    private fun handleUsbIntent(intent: Intent) {
        when (intent.action) {
            UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                val device: UsbDevice? = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                device?.let {
                    if (isPtpDevice(it)) {
                        updateStatus("USB device attached: ${it.deviceName}")
                        Log.d(TAG, "USB device attached: ${it.deviceName}")
                        
                        val usbManager = usbManager
                        if (usbManager != null && !usbManager.hasPermission(it)) {
                            requestUsbPermission(it)
                        } else if (usbManager != null) {
                            // Already have permission, initialize PTP service
                            updateStatus("USB device already has permission: ${it.deviceName}")
                            if (connectedCamera == null) {
                                ptpService?.initialize(this, intent, true)
                            }
                        }
                    }
                }
            }
            
            UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                val device: UsbDevice? = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                device?.let {
                    if (isPtpDevice(it)) {
                        updateStatus("USB device detached: ${it.deviceName}")
                        Log.d(TAG, "USB device detached: ${it.deviceName}")
                        
                        // Clear connected camera if it matches the detached device
                        connectedCamera?.let { camera ->
                            if (camera.deviceName.contains(it.deviceName)) {
                                connectedCamera = null
                                isLiveViewActive = false
                                enableButtons(false)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun isPtpDevice(device: UsbDevice): Boolean {
        // PTP devices can be identified in several ways:
        // 1. Device class 6 (Image) with subclass 1 (Still Image) and protocol 1 (Picture Transfer Protocol)
        // 2. Vendor-specific devices that implement PTP (class 0, with specific interfaces)
        // 3. Device name contains PTP indicators
        
        // Check for standard PTP class
        if (device.deviceClass == 6 && device.deviceSubclass == 1) {
            return true
        }
        
        // Check for vendor-specific PTP implementations
        if (device.deviceClass == 0 && device.interfaceCount > 0) {
            // Look for PTP interfaces
            for (i in 0 until device.interfaceCount) {
                val usbInterface = device.getInterface(i)
                if (usbInterface.interfaceClass == 6 && usbInterface.interfaceSubclass == 1) {
                    return true
                }
            }
        }
        
        // Check device name for common camera indicators
        val deviceName = device.deviceName.lowercase()
        return deviceName.contains("camera") || 
               deviceName.contains("ptp") || 
               deviceName.contains("eos") ||
               deviceName.contains("nikon") ||
               deviceName.contains("canon") ||
               deviceName.contains("sony")
    }

    private fun requestUsbPermission(device: UsbDevice) {
        val usbManager = usbManager ?: return
        
        if (!usbManager.hasPermission(device)) {
            updateStatus("Requesting USB permission for ${device.deviceName}")
            val permissionIntent = PendingIntent.getBroadcast(
                this, 
                0, 
                Intent(ACTION_USB_PERMISSION), 
                PendingIntent.FLAG_IMMUTABLE
            )
            usbManager.requestPermission(device, permissionIntent)
        }
    }

    private fun checkUsbPermissionBeforeOperation(): Boolean {
        val usbManager = usbManager ?: return false
        
        // Find the connected PTP device and check permission
        val deviceList = usbManager.deviceList.values
        for (device in deviceList) {
            if (isPtpDevice(device)) {
                if (usbManager.hasPermission(device)) {
                    return true
                } else {
                    // Permission lost, request it again
                    Log.w(TAG, "USB permission lost for ${device.deviceName}, requesting again")
                    requestUsbPermission(device)
                    return false
                }
            }
        }
        return false
    }

    private fun handleUsbError(e: Exception) {
        val errorMessage = e.message ?: "Unknown USB error"
        Log.e(TAG, "USB Error: $errorMessage", e)
        
        when {
            errorMessage.contains("permission revoked", ignoreCase = true) -> {
                updateStatus("USB permission revoked - reconnect camera")
                // Try to re-request permission
                checkUsbPermissionAndInitialize()
            }
            errorMessage.contains("disconnected", ignoreCase = true) -> {
                updateStatus("Camera disconnected")
                connectedCamera = null
                isLiveViewActive = false
                enableButtons(false)
            }
            else -> {
                updateStatus("USB Error: $errorMessage")
            }
        }
    }
}
