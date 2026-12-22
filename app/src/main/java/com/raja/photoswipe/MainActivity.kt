package com.raja.photoswipe

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Size
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs

class MainActivity : Activity() {
    private val photos = mutableListOf<Uri>()
    private val marked = mutableSetOf<Uri>()
    private val history = mutableListOf<Uri>()
    // Picker imports are review-only; cloud originals cannot be deleted through MediaStore.
    private val pickerImported = mutableSetOf<Uri>()
    private var index = 0
    private var zoomFactor = 1f
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var pinchInProgress = false
    private lateinit var scaleDetector: ScaleGestureDetector

    private lateinit var status: TextView
    private lateinit var photoView: ImageView
    private lateinit var deleteButton: Button
    private lateinit var emptyMessage: TextView
    private lateinit var accessButton: Button
    private lateinit var importButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()
        requestPhotoAccessIfNeeded()
    }

    private fun buildScreen() {
        status = TextView(this).apply {
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(35, 40, 48))
            setPadding(8, 16, 8, 12)
        }

        photoView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
            setBackgroundColor(Color.rgb(245, 246, 248))
            contentDescription = "Photo being reviewed"
        }

        emptyMessage = TextView(this).apply {
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.DKGRAY)
            text = "Your photos will appear here."
        }

        accessButton = makeButton("Allow access to all photos") { requestPhotoPermissions() }.apply {
            visibility = android.view.View.GONE
        }
        importButton = makeButton("Import from Google Photos / cloud") { openPhotoPicker() }

        val keepButton = makeButton("←  Keep") { choose(delete = false) }
        val undoButton = makeButton("Undo") { undo() }
        val markButton = makeButton("Delete  →") { choose(delete = true) }

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            val params = LinearLayout.LayoutParams(0, dp(54), 1f).apply {
                marginStart = dp(4)
                marginEnd = dp(4)
            }
            addView(keepButton, params)
            addView(undoButton, params)
            addView(markButton, params)
        }

        deleteButton = makeButton("Delete marked (0)") { confirmDelete() }.apply {
            isEnabled = false
        }

        val help = TextView(this).apply {
            text = "Swipe left to keep  •  Swipe right to mark for deletion"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.GRAY)
            setPadding(4, 10, 4, 8)
        }

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(14))
            setBackgroundColor(Color.WHITE)
            addView(status, LinearLayout.LayoutParams(-1, dp(48)))
            addView(accessButton, LinearLayout.LayoutParams(-1, dp(46)))
            addView(importButton, LinearLayout.LayoutParams(-1, dp(46)))
            addView(photoView, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(emptyMessage, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(help)
            addView(actions)
            addView(deleteButton, LinearLayout.LayoutParams(-1, dp(54)).apply {
                topMargin = dp(8)
            })
        }

        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Color.WHITE)
            addView(column)
        })
        setupSwipe()
    }

    private fun hasFullPhotoAccess(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasSomePhotoAccess(): Boolean {
        if (hasFullPhotoAccess()) return true
        return Build.VERSION.SDK_INT >= 34 &&
            checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun requestPhotoPermissions() {
        val permissions = if (Build.VERSION.SDK_INT >= 34) {
            arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            )
        } else if (Build.VERSION.SDK_INT >= 33) {
            arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        requestPermissions(permissions, REQUEST_PHOTOS)
    }

    private fun requestPhotoAccessIfNeeded() {
        if (hasFullPhotoAccess()) {
            accessButton.visibility = android.view.View.GONE
            loadPhotos()
        } else if (hasSomePhotoAccess()) {
            loadPhotos()
            accessButton.visibility = android.view.View.VISIBLE
        } else {
            requestPhotoPermissions()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_PHOTOS) {
            val granted = grantResults.any { it == PackageManager.PERMISSION_GRANTED }
            if (granted) {
                accessButton.visibility = if (hasFullPhotoAccess()) android.view.View.GONE else android.view.View.VISIBLE
                loadPhotos()
            } else showNoAccess()
        }
    }

    private fun loadPhotos() {
        photos.clear()
        pickerImported.clear()
        // VOLUME_EXTERNAL aggregates shared external-storage volumes, including
        // primary storage and available removable/SD storage.
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val projection = arrayOf(MediaStore.Images.Media._ID)
        runCatching {
            contentResolver.query(
                collection, projection, null, null,
                "${MediaStore.Images.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                while (cursor.moveToNext()) {
                    photos.add(ContentUris.withAppendedId(collection, cursor.getLong(idColumn)))
                }
            }
        }.onFailure {
            Toast.makeText(this, "Could not read device photo storage: ${it.message}", Toast.LENGTH_LONG).show()
        }

        index = 0
        history.clear()
        marked.clear()
        showCurrentPhoto()
        if (Build.VERSION.SDK_INT >= 34 && !hasFullPhotoAccess() && hasSomePhotoAccess()) {
            accessButton.visibility = android.view.View.VISIBLE
            accessButton.text = "Allow access to all photos (currently limited)"
        } else {
            accessButton.visibility = android.view.View.GONE
        }
    }

    // Android's system Photo Picker can surface cloud media providers (including Google Photos
    // when supported/configured on the device). Older Android versions use the document picker.
    private fun openPhotoPicker() {
        val intent = if (Build.VERSION.SDK_INT >= 33) {
            Intent(MediaStore.ACTION_PICK_IMAGES).apply {
                type = "image/*"
                putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, 100)
            }
        } else {
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }
        }
        try {
            startActivityForResult(intent, REQUEST_IMPORT)
        } catch (_: Exception) {
            Toast.makeText(this, "Photo picker is not available on this device.", Toast.LENGTH_LONG).show()
        }
    }

    private fun addPickedPhotos(data: android.content.Intent?) {
        if (data == null) return
        val selected = mutableListOf<Uri>()
        data.data?.let { selected.add(it) }
        data.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let { selected.add(it) }
        }
        var added = 0
        selected.distinct().forEach { uri ->
            runCatching {
                contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            if (uri !in photos) {
                photos.add(uri)
                pickerImported.add(uri)
                added++
            }
        }
        if (added > 0) {
            index = (photos.size - added).coerceAtLeast(0)
            showCurrentPhoto()
            Toast.makeText(this, "$added photo(s) imported for review", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "No new photos selected", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showCurrentPhoto() {
        photoView.animate().cancel()
        resetZoom()
        photoView.rotation = 0f
        photoView.setImageDrawable(null)
        deleteButton.text = "Delete marked (${marked.size})"
        deleteButton.isEnabled = marked.isNotEmpty()

        val uri = photos.getOrNull(index)
        if (uri == null) {
            status.text = if (photos.isEmpty()) "No photos found" else "All photos reviewed"
            emptyMessage.text = if (photos.isEmpty()) {
                "No accessible photos found. Check photo permission in Settings."
            } else {
                "You're all caught up.\n\nYou marked ${marked.size} photo(s) for deletion."
            }
            emptyMessage.visibility = android.view.View.VISIBLE
            photoView.visibility = android.view.View.INVISIBLE
            return
        }

        emptyMessage.visibility = android.view.View.GONE
        photoView.visibility = android.view.View.VISIBLE
        status.text = "${index + 1} of ${photos.size}     •     ${marked.size} marked"

        Thread {
            // Decode a larger image than a gallery thumbnail for crisp previews and zoom.
            val bitmap = runCatching { decodeHighResolution(uri) }.getOrNull()
                ?: runCatching { contentResolver.loadThumbnail(uri, Size(1600, 2000), null) }.getOrNull()
            runOnUiThread {
                if (photos.getOrNull(index) == uri) {
                    if (bitmap != null) photoView.setImageBitmap(bitmap)
                    else status.text = "${index + 1} of ${photos.size} • Unable to preview photo"
                }
            }
        }.start()
    }

    private fun choose(delete: Boolean) {
        val uri = photos.getOrNull(index) ?: return
        if (delete) marked.add(uri) else marked.remove(uri)
        history.add(uri)
        index++
        showCurrentPhoto()
    }

    private fun undo() {
        val last = history.removeLastOrNull() ?: return
        marked.remove(last)
        index = (index - 1).coerceAtLeast(0)
        showCurrentPhoto()
    }

    private fun decodeHighResolution(uri: Uri): android.graphics.Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        } ?: return null

        val screen = resources.displayMetrics
        val targetLongestSide = minOf(maxOf(screen.widthPixels, screen.heightPixels) * 3, 6000)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= targetLongestSide) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
        }
        return contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        }
    }

    private fun resetZoom() {
        zoomFactor = 1f
        photoView.scaleX = 1f
        photoView.scaleY = 1f
        photoView.translationX = 0f
        photoView.translationY = 0f
        photoView.pivotX = photoView.width / 2f
        photoView.pivotY = photoView.height / 2f
    }

    private fun setupSwipe() {
        scaleDetector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                pinchInProgress = true
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoomFactor = (zoomFactor * detector.scaleFactor).coerceIn(1f, 5f)
                photoView.pivotX = detector.focusX
                photoView.pivotY = detector.focusY
                photoView.scaleX = zoomFactor
                photoView.scaleY = zoomFactor
                status.text = "Zoom " + String.format("%.1f", zoomFactor) + "×  •  Pinch to zoom"
                return true
            }
        })

        photoView.setOnTouchListener { view, event ->
            scaleDetector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastTouchX = event.rawX
                    lastTouchY = event.rawY
                    pinchInProgress = false
                    true
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    pinchInProgress = true
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (event.pointerCount > 1 || scaleDetector.isInProgress || pinchInProgress) {
                        true
                    } else if (zoomFactor > 1.01f) {
                        val dx = event.rawX - lastTouchX
                        val dy = event.rawY - lastTouchY
                        view.translationX += dx
                        view.translationY += dy
                        lastTouchX = event.rawX
                        lastTouchY = event.rawY
                        true
                    } else {
                        val dx = event.rawX - lastTouchX
                        view.translationX = dx
                        view.rotation = (dx / 40f).coerceIn(-12f, 12f)
                        status.text = if (dx > 0) "Mark for deletion →" else "← Keep"
                        true
                    }
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    pinchInProgress = true
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (pinchInProgress || zoomFactor > 1.01f) {
                        pinchInProgress = false
                        true
                    } else {
                        val dx = event.rawX - lastTouchX
                        val dy = event.rawY - lastTouchY
                        if (abs(dx) > view.width / 4 && abs(dx) > abs(dy)) {
                            choose(delete = dx > 0)
                        } else {
                            showCurrentPhoto()
                        }
                        true
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    pinchInProgress = false
                    if (zoomFactor <= 1.01f) showCurrentPhoto()
                    true
                }
                else -> true
            }
        }
    }

    private fun confirmDelete() {
        if (marked.isEmpty()) return
        // Cloud-provider items cannot be deleted through MediaStore. Remove them from this
        // review queue only; their originals remain in Google Photos/cloud storage.
        val cloudItems = marked.filter { it in pickerImported }
        if (cloudItems.isNotEmpty()) {
            photos.removeAll(cloudItems.toSet())
            marked.removeAll(cloudItems.toSet())
            pickerImported.removeAll(cloudItems.toSet())
            index = index.coerceAtMost(photos.size)
        }
        if (marked.isEmpty()) {
            showCurrentPhoto()
            Toast.makeText(this, "Cloud photos removed from review only; originals were not deleted.", Toast.LENGTH_LONG).show()
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            Toast.makeText(this, "Deletion confirmation requires Android 11 or newer.", Toast.LENGTH_LONG).show()
            return
        }
        val localMarked = marked.filter { it !in pickerImported }
        if (localMarked.isEmpty()) return
        val request = MediaStore.createDeleteRequest(contentResolver, localMarked)
        try {
            startIntentSenderForResult(request.intentSender, REQUEST_DELETE, null, 0, 0, 0)
        } catch (_: Exception) {
            Toast.makeText(this, "Could not open Android delete confirmation.", Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Deprecated by Android; retained for MediaStore delete confirmation result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_IMPORT && resultCode == RESULT_OK) {
            addPickedPhotos(data)
        } else if (requestCode == REQUEST_DELETE && resultCode == RESULT_OK) {
            Toast.makeText(this, "Selected local photos deleted.", Toast.LENGTH_SHORT).show()
            loadPhotos()
        }
    }

    private fun showNoAccess() {
        status.text = "Photo access required"
        emptyMessage.text = "Allow photo access to use Photo Swipe. You can change this in Android Settings."
        emptyMessage.visibility = android.view.View.VISIBLE
        photoView.visibility = android.view.View.INVISIBLE
        accessButton.visibility = android.view.View.VISIBLE
        accessButton.text = "Grant photo access"
    }

    private fun makeButton(label: String, action: () -> Unit) =
        Button(this).apply {
            text = label
            textSize = 13f
            isAllCaps = false
            setOnClickListener { action() }
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val REQUEST_PHOTOS = 100
        private const val REQUEST_DELETE = 200
        private const val REQUEST_IMPORT = 300
    }
}
