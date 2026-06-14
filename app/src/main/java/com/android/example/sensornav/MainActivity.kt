package com.android.example.sensornav

import android.app.Activity
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.widget.TextView
import kotlin.math.atan2
import kotlin.math.sqrt

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.location.Location
import android.widget.Button
import android.widget.Toast
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.Priority
import java.text.DateFormat
import java.util.Date
import android.os.Looper

class MainActivity : Activity(), SensorEventListener {

    private lateinit var sensorManager: SensorManager
    private lateinit var fusedLocationClient: FusedLocationProviderClient

    private var accelerometer: Sensor? = null
    private var magnetometer: Sensor? = null

    private lateinit var sensorStatusTextView: TextView
    private lateinit var accelerometerDataTextView: TextView
    private lateinit var tiltDataTextView: TextView
    private lateinit var shakeStatusTextView: TextView
    private lateinit var magnetometerDataTextView: TextView
    private lateinit var compassDataTextView: TextView

    private lateinit var getLocationButton: Button
    private lateinit var liveTrackingButton: Button
    private lateinit var setHomeLocationButton: Button
    private lateinit var locationStatusTextView: TextView
    private lateinit var locationDataTextView: TextView
    private lateinit var homeLocationTextView: TextView
    private lateinit var distanceToHomeTextView: TextView

    private val accelerometerValues = FloatArray(3)
    private val magnetometerValues = FloatArray(3)

    private var hasAccelerometerReading = false
    private var hasMagnetometerReading = false

    private var lastShakeTime = 0L
    private val shakeThreshold = 18.0f
    private val shakeCooldownMillis = 900L

    private var currentLocation: Location? = null
    private var homeLocation: Location? = null

    private var pendingLocationAction = LocationAction.NONE
    private enum class LocationAction {
        NONE,
        ONE_TIME_LOCATION,
        LIVE_TRACKING
    }

    private val locationPermissionRequestCode = 1001
    private var isLiveTracking = false
    private val liveTrackingIntervalMillis = 1000L

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(locationResult: LocationResult) {
            val location = locationResult.lastLocation ?: return

            currentLocation = location
            updateLocationUi(location)
            updateDistanceToHomeUi()

            locationStatusTextView.text =
                "Location status: live tracking update received"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        sensorStatusTextView = findViewById(R.id.sensorStatusTextView)
        accelerometerDataTextView = findViewById(R.id.accelerometerDataTextView)
        tiltDataTextView = findViewById(R.id.tiltDataTextView)
        shakeStatusTextView = findViewById(R.id.shakeStatusTextView)
        magnetometerDataTextView = findViewById(R.id.magnetometerDataTextView)
        compassDataTextView = findViewById(R.id.compassDataTextView)

        getLocationButton = findViewById(R.id.getLocationButton)
        liveTrackingButton = findViewById(R.id.liveTrackingButton)
        setHomeLocationButton = findViewById(R.id.setHomeLocationButton)
        locationStatusTextView = findViewById(R.id.locationStatusTextView)
        locationDataTextView = findViewById(R.id.locationDataTextView)
        homeLocationTextView = findViewById(R.id.homeLocationTextView)
        distanceToHomeTextView = findViewById(R.id.distanceToHomeTextView)

        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)

        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        magnetometer = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

        updateSensorAvailabilityText()
        updateLocationPermissionText()

        getLocationButton.setOnClickListener {
            handleGetCurrentLocationButtonClick()
        }

        liveTrackingButton.setOnClickListener {
            toggleLiveTracking()
        }

        setHomeLocationButton.setOnClickListener {
            setHomeHere()
        }
    }

    override fun onResume() {
        super.onResume()

        accelerometer?.also { sensor ->
            sensorManager.registerListener(
                this,
                sensor,
                SensorManager.SENSOR_DELAY_UI
            )
        }

        magnetometer?.also { sensor ->
            sensorManager.registerListener(
                this,
                sensor,
                SensorManager.SENSOR_DELAY_UI
            )
        }
    }

    override fun onPause() {
        super.onPause()
        sensorManager.unregisterListener(this)
        stopLiveTracking()
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return

        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                System.arraycopy(event.values, 0, accelerometerValues, 0, accelerometerValues.size)
                hasAccelerometerReading = true
                updateAccelerometerUi()
                updateTiltUi()
                updateShakeUi()
            }

            Sensor.TYPE_MAGNETIC_FIELD -> {
                System.arraycopy(event.values, 0, magnetometerValues, 0, magnetometerValues.size)
                hasMagnetometerReading = true
                updateMagnetometerUi()
            }
        }

        updateCompassUi()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // Not needed for this first sensor display.
    }

    private fun updateSensorAvailabilityText() {
        val accelerometerStatus = if (accelerometer != null) {
            "Accelerometer: available"
        } else {
            "Accelerometer: NOT available"
        }

        val magnetometerStatus = if (magnetometer != null) {
            "Magnetometer: available"
        } else {
            "Magnetometer: NOT available"
        }

        sensorStatusTextView.text = "$accelerometerStatus\n$magnetometerStatus"
    }

    private fun updateAccelerometerUi() {
        val x = accelerometerValues[0]
        val y = accelerometerValues[1]
        val z = accelerometerValues[2]

        accelerometerDataTextView.text =
            "X: ${formatNumber(x)} m/s²\n" +
                    "Y: ${formatNumber(y)} m/s²\n" +
                    "Z: ${formatNumber(z)} m/s²"
    }

    private fun updateTiltUi() {
        val x = accelerometerValues[0]
        val y = accelerometerValues[1]
        val z = accelerometerValues[2]

        val pitchRadians = atan2(-x, sqrt(y * y + z * z))
        val rollRadians = atan2(y, z)

        val pitchDegrees = Math.toDegrees(pitchRadians.toDouble())
        val rollDegrees = Math.toDegrees(rollRadians.toDouble())

        tiltDataTextView.text =
            "Pitch: ${formatNumber(pitchDegrees)}°\n" +
                    "Roll: ${formatNumber(rollDegrees)}°"
    }

    private fun updateShakeUi() {
        val x = accelerometerValues[0]
        val y = accelerometerValues[1]
        val z = accelerometerValues[2]

        val accelerationMagnitude = sqrt(x * x + y * y + z * z)
        val currentTime = System.currentTimeMillis()

        if (
            accelerationMagnitude > shakeThreshold &&
            currentTime - lastShakeTime > shakeCooldownMillis
        ) {
            lastShakeTime = currentTime
            shakeStatusTextView.text = "Shake status: Shake detected!"
        } else if (currentTime - lastShakeTime > shakeCooldownMillis) {
            shakeStatusTextView.text = "Shake status: No shake detected"
        }
    }

    private fun updateMagnetometerUi() {
        val x = magnetometerValues[0]
        val y = magnetometerValues[1]
        val z = magnetometerValues[2]

        magnetometerDataTextView.text =
            "X: ${formatNumber(x)} μT\n" +
                    "Y: ${formatNumber(y)} μT\n" +
                    "Z: ${formatNumber(z)} μT"
    }

    private fun updateCompassUi() {
        if (!hasAccelerometerReading || !hasMagnetometerReading) {
            compassDataTextView.text = "Heading: waiting for both sensors..."
            return
        }

        val rotationMatrix = FloatArray(9)
        val orientationAngles = FloatArray(3)

        val success = SensorManager.getRotationMatrix(
            rotationMatrix,
            null,
            accelerometerValues,
            magnetometerValues
        )

        if (!success) {
            compassDataTextView.text = "Heading: unable to calculate"
            return
        }

        SensorManager.getOrientation(rotationMatrix, orientationAngles)

        val azimuthRadians = orientationAngles[0]
        var azimuthDegrees = Math.toDegrees(azimuthRadians.toDouble()).toFloat()

        if (azimuthDegrees < 0) {
            azimuthDegrees += 360f
        }

        compassDataTextView.text =
            "Heading: ${formatNumber(azimuthDegrees)}° ${headingToDirection(azimuthDegrees)}"
    }

    private fun handleGetCurrentLocationButtonClick() {
        if (!hasLocationPermission()) {
            pendingLocationAction = LocationAction.ONE_TIME_LOCATION

            locationStatusTextView.text = "Location status: requesting permission..."
            requestPermissions(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ),
                locationPermissionRequestCode
            )
            return
        }

        requestCurrentLocationFromDevice()
    }

    private fun hasLocationPermission(): Boolean {
        val fineLocationGranted =
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

        val coarseLocationGranted =
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

        return fineLocationGranted || coarseLocationGranted
    }

    private fun updateLocationPermissionText() {
        locationStatusTextView.text = if (hasLocationPermission()) {
            "Location status: permission granted. Tap Get Current Location."
        } else {
            "Location status: permission not granted. Tap Get Current Location to request permission."
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestCurrentLocationFromDevice() {
        locationStatusTextView.text = "Location status: requesting current location..."

        fusedLocationClient.getCurrentLocation(
            Priority.PRIORITY_HIGH_ACCURACY,
            null
        ).addOnSuccessListener { location ->
            if (location != null) {
                currentLocation = location
                updateLocationUi(location)
                updateDistanceToHomeUi()
            } else {
                locationStatusTextView.text =
                    "Location status: current location was null. Trying last known location..."
                requestLastKnownLocationFallback()
            }
        }.addOnFailureListener { exception ->
            locationStatusTextView.text =
                "Location status: request failed: ${exception.message}"
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestLastKnownLocationFallback() {
        fusedLocationClient.lastLocation
            .addOnSuccessListener { location ->
                if (location != null) {
                    currentLocation = location
                    updateLocationUi(location)
                    updateDistanceToHomeUi()
                } else {
                    locationStatusTextView.text =
                        "Location status: no current or last known location available. Set an emulator location and try again."
                }
            }
            .addOnFailureListener { exception ->
                locationStatusTextView.text =
                    "Location status: fallback failed: ${exception.message}"
            }
    }

    private fun updateLocationUi(location: Location) {
        val providerText = location.provider ?: "unknown"
        val altitudeText = if (location.hasAltitude()) {
            "${formatNumber(location.altitude)} m"
        } else {
            "Not available"
        }

        val timeText = DateFormat.getTimeInstance().format(Date(location.time))

        locationStatusTextView.text = "Location status: location received"

        locationDataTextView.text =
            "Latitude: ${formatNumber(location.latitude)}\n" +
                    "Longitude: ${formatNumber(location.longitude)}\n" +
                    "Accuracy: ${formatNumber(location.accuracy)} m\n" +
                    "Altitude: $altitudeText\n" +
                    "Provider: $providerText\n" +
                    "Time: $timeText"
    }

    private fun toggleLiveTracking() {
        if (isLiveTracking) {
            stopLiveTracking()
        } else {
            startLiveTracking()
        }
    }

    @SuppressLint("MissingPermission")
    private fun startLiveTracking() {
        if (!hasLocationPermission()) {
            pendingLocationAction = LocationAction.LIVE_TRACKING

            locationStatusTextView.text = "Location status: requesting permission for live tracking..."
            requestPermissions(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ),
                locationPermissionRequestCode
            )
            return
        }

        val locationRequest = LocationRequest.Builder(
            Priority.PRIORITY_HIGH_ACCURACY,
            liveTrackingIntervalMillis
        )
            .setMinUpdateIntervalMillis(liveTrackingIntervalMillis)
            .setMaxUpdateDelayMillis(liveTrackingIntervalMillis * 2)
            .build()

        fusedLocationClient.requestLocationUpdates(
            locationRequest,
            locationCallback,
            Looper.getMainLooper()
        ).addOnSuccessListener {
            isLiveTracking = true
            liveTrackingButton.text = "Stop Live Tracking"
            locationStatusTextView.text =
                "Location status: live tracking started. Updates every 6-10 seconds."
        }.addOnFailureListener { exception ->
            locationStatusTextView.text =
                "Location status: could not start live tracking: ${exception.message}"
        }
    }

    private fun stopLiveTracking() {
        if (!isLiveTracking) return

        fusedLocationClient.removeLocationUpdates(locationCallback)

        isLiveTracking = false
        liveTrackingButton.text = "Start Live Tracking"
        locationStatusTextView.text = "Location status: live tracking stopped"
    }

    private fun setHomeHere() {
        val location = currentLocation

        if (location == null) {
            Toast.makeText(
                this,
                "Get your current location before setting home.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        homeLocation = Location("home").apply {
            latitude = location.latitude
            longitude = location.longitude
        }

        homeLocationTextView.text =
            "Home location:\nLatitude: ${formatNumber(location.latitude)}\n" +
                    "Longitude: ${formatNumber(location.longitude)}"

        updateDistanceToHomeUi()
    }

    private fun updateDistanceToHomeUi() {
        val current = currentLocation
        val home = homeLocation

        if (current == null || home == null) {
            distanceToHomeTextView.text = "Distance to home: --"
            return
        }

        val results = FloatArray(2)

        Location.distanceBetween(
            current.latitude,
            current.longitude,
            home.latitude,
            home.longitude,
            results
        )

        val distanceMeters = results[0]
        var bearingDegrees = results[1]

        if (bearingDegrees < 0) {
            bearingDegrees += 360f
        }

        distanceToHomeTextView.text =
            "Distance to home: ${formatNumber(distanceMeters)} m\n" +
                    "Bearing to home: ${formatNumber(bearingDegrees)}° ${headingToDirection(bearingDegrees)}"
    }

    @Suppress("DEPRECATION")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)

        if (requestCode == locationPermissionRequestCode) {
            val permissionGranted = grantResults.any {
                it == PackageManager.PERMISSION_GRANTED
            }

            if (permissionGranted) {
                locationStatusTextView.text = "Location status: permission granted."

                when (pendingLocationAction) {
                    LocationAction.ONE_TIME_LOCATION -> requestCurrentLocationFromDevice()
                    LocationAction.LIVE_TRACKING -> startLiveTracking()
                    LocationAction.NONE -> updateLocationPermissionText()
                }

                pendingLocationAction = LocationAction.NONE
            } else {
                pendingLocationAction = LocationAction.NONE
                locationStatusTextView.text =
                    "Location status: permission denied. GPS features cannot run without location permission."
            }
        }
    }

    private fun headingToDirection(degrees: Float): String {
        return when {
            degrees >= 337.5f || degrees < 22.5f -> "N"
            degrees < 67.5f -> "NE"
            degrees < 112.5f -> "E"
            degrees < 157.5f -> "SE"
            degrees < 202.5f -> "S"
            degrees < 247.5f -> "SW"
            degrees < 292.5f -> "W"
            else -> "NW"
        }
    }

    private fun formatNumber(value: Float): String {
        return String.format("%.2f", value)
    }

    private fun formatNumber(value: Double): String {
        return String.format("%.6f", value)
    }
}