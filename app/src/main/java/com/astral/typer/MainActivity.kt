package com.astral.typer

import android.app.AlertDialog
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.astral.typer.databinding.ActivityMainBinding
import com.astral.typer.databinding.DialogNewProjectBinding
import com.astral.typer.utils.ColorPickerHelper
import com.astral.typer.utils.ProjectManager
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var currentThemeName: String = ""

    private val getContent = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let { openEditorWithImage(it) }
    }

    // Open Project (.atd) picker
    private val openProjectLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            val fileName = getFileName(it)
            val safeName = if (fileName.isNotBlank()) {
                if (fileName.endsWith(".atd", ignoreCase = true)) fileName else "$fileName.atd"
            } else {
                "project.atd"
            }
            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    val inputStream = contentResolver.openInputStream(it)
                    val tempFile = File(cacheDir, safeName)
                    tempFile.outputStream().use { out ->
                        inputStream?.copyTo(out)
                    }
                    withContext(Dispatchers.Main) {
                        openProject(tempFile)
                    }
                } catch(e: Exception) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(this@MainActivity, "Failed to open project file", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            window.setFlags(
                android.view.WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                android.view.WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
            )
        }
        ThemeHelper.applyTheme(this)
        currentThemeName = getSharedPreferences("app_prefs", MODE_PRIVATE).getString("app_theme", "Light Grey") ?: "Light Grey"
        super.onCreate(savedInstanceState)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        checkFirstRun()

        binding.btnNewProject.setOnClickListener {
            showNewProjectDialog()
        }

        binding.btnOpenProject.setOnClickListener {
            openProjectLauncher.launch(arrayOf("application/octet-stream", "*/*"))
        }

        binding.btnImportImage.setOnClickListener {
            getContent.launch("image/*")
        }

        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return

        val action = intent.action
        val type = intent.type

        if (Intent.ACTION_SEND == action && type != null) {
            (intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))?.let { uri ->
                handleUri(uri)
            }
        } else if (Intent.ACTION_VIEW == action) {
            intent.data?.let { uri ->
                handleUri(uri)
            }
        }
    }

    private fun handleUri(uri: Uri) {
        val fileName = getFileName(uri).lowercase()
        val mimeType = contentResolver.getType(uri)

        when {
            mimeType?.startsWith("image/") == true -> {
                openEditorWithImage(uri)
            }
            fileName.endsWith(".atd") -> {
                openProjectFromUri(uri)
            }
            fileName.endsWith(".ttf") || fileName.endsWith(".otf") ||
                    mimeType == "font/ttf" || mimeType == "font/otf" -> {
                importFontFromUri(uri)
            }
            fileName.endsWith(".pdf") || mimeType == "application/pdf" || mimeType == "application/x-pdf" -> {
                importPdfFromUri(uri)
            }
            fileName.endsWith(".zip") || mimeType == "application/zip" || mimeType == "application/x-zip-compressed" -> {
                importZipFromUri(uri)
            }
            else -> {
                // Try to open as image if mime type is null but it might be an image
                if (mimeType == null && (fileName.endsWith(".png") || fileName.endsWith(".jpg") || fileName.endsWith(".jpeg") || fileName.endsWith(".webp"))) {
                    openEditorWithImage(uri)
                } else {
                    Toast.makeText(this, "Unsupported file type", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun importPdfFromUri(uri: Uri) {
        val fileName = getFileName(uri).replace(".pdf", "", ignoreCase = true)
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_import_loading, null)
        val progressBar = dialogView.findViewById<android.widget.ProgressBar>(R.id.importProgressBar)
        val tvStatus = dialogView.findViewById<TextView>(R.id.tvImportStatus)

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .setCancelable(false)
            .create()
        dialog.show()

        lifecycleScope.launch(Dispatchers.IO) {
            val success = ProjectManager.importPdfContent(this@MainActivity, uri, fileName) { current, total ->
                runOnUiThread {
                    progressBar.max = total
                    progressBar.progress = current
                    tvStatus.text = "Importing $current/$total..."
                }
            }
            withContext(Dispatchers.Main) {
                dialog.dismiss()
                if (success) {
                    Toast.makeText(this@MainActivity, "Imported $fileName successfully", Toast.LENGTH_SHORT).show()
                    setupRecentProjects()
                } else {
                    Toast.makeText(this@MainActivity, "Failed to import PDF", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun importZipFromUri(uri: Uri) {
        val fileName = getFileName(uri).replace(".zip", "", ignoreCase = true)
        lifecycleScope.launch(Dispatchers.IO) {
            // Check zip contents first to determine if it contains project files or only font files
            var hasProjectContent = false
            var hasFontContent = false
            try {
                contentResolver.openInputStream(uri)?.use { stream ->
                    val zis = java.util.zip.ZipInputStream(stream)
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val name = entry.name.lowercase()
                        if (!entry.isDirectory && !name.startsWith(".") && !name.contains("__macosx")) {
                            if (name.endsWith(".atd") || name.endsWith("project.json") ||
                                name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".webp")) {
                                if (!name.endsWith("thumbnail.png")) {
                                    hasProjectContent = true
                                }
                            }
                            if (name.endsWith(".ttf") || name.endsWith(".otf")) {
                                hasFontContent = true
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }

            if (!hasProjectContent && hasFontContent) {
                withContext(Dispatchers.Main) {
                    importFontFromUri(uri)
                }
                return@launch
            }

            withContext(Dispatchers.Main) {
                val dialogView = LayoutInflater.from(this@MainActivity).inflate(R.layout.dialog_import_loading, null)
                val progressBar = dialogView.findViewById<android.widget.ProgressBar>(R.id.importProgressBar)
                val tvStatus = dialogView.findViewById<TextView>(R.id.tvImportStatus)

                val dialog = AlertDialog.Builder(this@MainActivity)
                    .setView(dialogView)
                    .setCancelable(false)
                    .create()
                dialog.show()

                lifecycleScope.launch(Dispatchers.IO) {
                    val success = ProjectManager.importZipContent(this@MainActivity, uri, fileName) { current, total ->
                        runOnUiThread {
                            progressBar.max = total
                            progressBar.progress = current
                            tvStatus.text = "Importing $current/$total..."
                        }
                    }
                    withContext(Dispatchers.Main) {
                        dialog.dismiss()
                        if (success) {
                            Toast.makeText(this@MainActivity, "Imported $fileName successfully", Toast.LENGTH_SHORT).show()
                            setupRecentProjects()
                        } else if (hasFontContent) {
                            importFontFromUri(uri)
                        } else {
                            Toast.makeText(this@MainActivity, "Failed to import zip", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }
    }

    private fun openProjectFromUri(uri: Uri) {
        val fileName = getFileName(uri)
        val safeName = if (fileName.isNotBlank()) {
            if (fileName.endsWith(".atd", ignoreCase = true)) fileName else "$fileName.atd"
        } else {
            "project.atd"
        }
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val inputStream = contentResolver.openInputStream(uri)
                val tempFile = File(cacheDir, safeName)
                tempFile.outputStream().use { out ->
                    inputStream?.copyTo(out)
                }
                withContext(Dispatchers.Main) {
                    openProject(tempFile)
                }
            } catch(e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@MainActivity, "Failed to open project file", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun importFontFromUri(uri: Uri) {
        lifecycleScope.launch(Dispatchers.IO) {
            val success = com.astral.typer.utils.FontManager.importFont(this@MainActivity, uri)
            withContext(Dispatchers.Main) {
                if (success) {
                    Toast.makeText(this@MainActivity, "Font imported successfully", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this@MainActivity, "Failed to import font", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun getFileName(uri: Uri): String {
        var result: String? = null
        if (uri.scheme == "content") {
            val cursor = contentResolver.query(uri, null, null, null, null)
            try {
                if (cursor != null && cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) {
                        result = cursor.getString(index)
                    }
                }
            } finally {
                cursor?.close()
            }
        }
        if (result == null) {
            val path = uri.path
            if (path != null) {
                val cut = path.lastIndexOf('/')
                result = if (cut != -1) path.substring(cut + 1) else path
            }
        }
        return result ?: ""
    }

    private var recoveryDialog: AlertDialog? = null

    override fun onResume() {
        super.onResume()
        val prefsTheme = getSharedPreferences("app_prefs", MODE_PRIVATE).getString("app_theme", "Light Grey") ?: "Light Grey"
        if (prefsTheme != currentThemeName) {
            recreate()
            return
        }
        setupRecentProjects()
        checkSessionRecovery()
    }

    private fun checkSessionRecovery() {
        if (recoveryDialog?.isShowing == true) return
        if (ProjectManager.hasSessionRecovery(this)) {
            val info = ProjectManager.getSessionRecoveryInfo(this)
            recoveryDialog = AlertDialog.Builder(this)
                .setTitle("Pulihkan Sesi Edit?")
                .setMessage("Ditemukan draf sesi pengeditan sebelumnya yang belum disimpan. Apakah Anda ingin memulihkannya?")
                .setPositiveButton("Pulihkan") { dialog, _ ->
                    dialog.dismiss()
                    val recoveryDir = File(cacheDir, "session_recovery")
                    val intent = Intent(this@MainActivity, EditorActivity::class.java).apply {
                        putExtra("PROJECT_PATH", recoveryDir.absolutePath)
                        putExtra("IS_SESSION_RECOVERY", true)
                        putExtra("RECOVERY_PROJECT_NAME", info?.projectName)
                        putExtra("RECOVERY_PARENT_FOLDER", info?.parentFolderName)
                    }
                    startActivity(intent)
                }
                .setNegativeButton("Abaikan") { dialog, _ ->
                    dialog.dismiss()
                    ProjectManager.clearSessionRecovery(this)
                }
                .setCancelable(false)
                .create()
            recoveryDialog?.show()
        }
    }

    private fun setupRecentProjects() {
        lifecycleScope.launch(Dispatchers.IO) {
            val allProjects = ProjectManager.getRecentProjects(this@MainActivity)
            val projects = allProjects.take(5)
            withContext(Dispatchers.Main) {
                val showSavingCard = ProjectManager.isSaving

                if (true) {
                    binding.tvRecentLabel.visibility = View.VISIBLE
                    binding.recentRecycler.visibility = View.VISIBLE

                    binding.recentRecycler.layoutManager = LinearLayoutManager(this@MainActivity, LinearLayoutManager.HORIZONTAL, false)
                    binding.recentRecycler.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                            val layout = LinearLayout(parent.context).apply {
                                orientation = LinearLayout.VERTICAL
                                layoutParams = RecyclerView.LayoutParams(
                                    (120 * resources.displayMetrics.density).toInt(),
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                ).apply { setMargins(8,0,8,0) }
                                background = GradientDrawable().apply {
                                                                          setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@MainActivity, com.astral.typer.R.attr.appCardBgColor))
                                     cornerRadius = 16f
                                     setStroke(com.astral.typer.utils.ThemeUtils.getDimensionFromAttr(this@MainActivity, com.astral.typer.R.attr.appCardBorderWidth).toInt(), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@MainActivity, com.astral.typer.R.attr.appCardBorderColor))
                                }
                                setPadding(8,8,8,8)
                            }

                            val thumbContainer = android.widget.FrameLayout(parent.context).apply {
                                id = View.generateViewId()
                                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
                                isDuplicateParentStateEnabled = true
                            }

                            val img = ImageView(parent.context).apply {
                                id = View.generateViewId()
                                layoutParams = android.widget.FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                scaleType = ImageView.ScaleType.CENTER_INSIDE // Default for view all
                            }

                            val folderStack = com.astral.typer.views.FolderStackThumbnailView(parent.context).apply {
                                id = View.generateViewId()
                                layoutParams = android.widget.FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                isDuplicateParentStateEnabled = true
                                visibility = View.GONE
                            }

                            thumbContainer.addView(img)
                            thumbContainer.addView(folderStack)

                            val text = TextView(parent.context).apply {
                                id = View.generateViewId()
                                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                                gravity = Gravity.CENTER
                                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@MainActivity, com.astral.typer.R.attr.appTextColorPrimary))
                                textSize = 12f
                                maxLines = 1
                                ellipsize = android.text.TextUtils.TruncateAt.END
                            }

                            layout.addView(thumbContainer)
                            layout.addView(text)

                            return object : RecyclerView.ViewHolder(layout) {}
                        }

                        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                            val layout = holder.itemView as LinearLayout
                            val thumbContainer = layout.getChildAt(0) as android.widget.FrameLayout
                            val img = thumbContainer.getChildAt(0) as ImageView
                            val folderStack = thumbContainer.getChildAt(1) as com.astral.typer.views.FolderStackThumbnailView
                            val text = layout.getChildAt(1) as TextView

                            val itemCount = itemCount
                            val isViewAll = position == itemCount - 1

                            if (isViewAll) {
                                // View All Card
                                folderStack.visibility = View.GONE
                                img.visibility = View.VISIBLE
                                text.text = "View All"
                                text.setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@MainActivity, com.astral.typer.R.attr.appTextColorPrimary))
                                img.setImageResource(android.R.drawable.ic_menu_view)
                                img.setColorFilter(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@MainActivity, com.astral.typer.R.attr.appIconTint))
                                img.scaleType = ImageView.ScaleType.CENTER_INSIDE
                                holder.itemView.setOnClickListener {
                                    startActivity(Intent(this@MainActivity, RecentActivity::class.java))
                                }
                            } else if (showSavingCard && position == 0) {
                                // Saving Placeholder
                                folderStack.visibility = View.GONE
                                img.visibility = View.VISIBLE
                                text.text = "Saving..."
                                text.setTextColor(Color.YELLOW)
                                img.setImageResource(android.R.drawable.ic_popup_sync)
                                img.setColorFilter(Color.YELLOW)
                                img.scaleType = ImageView.ScaleType.CENTER_INSIDE
                                holder.itemView.setOnClickListener(null)
                            } else {
                                val projectIndex = if (showSavingCard) position - 1 else position
                                if (projectIndex >= 0 && projectIndex < projects.size) {
                                    val file = projects[projectIndex]

                                    val name = if (file.isDirectory) file.name else file.nameWithoutExtension
                                    if (name.startsWith("autosave")) {
                                        if (name.startsWith("autosave_")) {
                                            val suffix = name.substringAfter("autosave_")
                                            try {
                                                val timestamp = suffix.toLong()
                                                val sdf = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                                                text.text = "Auto Save (${sdf.format(Date(timestamp))})"
                                            } catch (e: Exception) {
                                                text.text = if (suffix == "default") "Auto Save" else "Auto Save ($suffix)"
                                            }
                                        } else {
                                            text.text = "Auto Save"
                                        }
                                        text.setTextColor(Color.YELLOW)
                                    } else {
                                        text.text = name
                                        text.setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@MainActivity, com.astral.typer.R.attr.appTextColorPrimary))
                                    }

                                    val isSubFolder = file.isDirectory && !ProjectManager.isProjectDirectory(this@MainActivity, file)
                                    val targetTag = file.absolutePath
                                    img.tag = targetTag
                                    folderStack.tag = targetTag

                                    if (isSubFolder) {
                                        img.visibility = View.GONE
                                        folderStack.visibility = View.VISIBLE
                                        folderStack.clearThumbnails()

                                        lifecycleScope.launch(Dispatchers.IO) {
                                            val (thumbs, totalCount) = ProjectManager.loadFolderThumbnails(this@MainActivity, file, 4)
                                            withContext(Dispatchers.Main) {
                                                if (folderStack.tag == targetTag) {
                                                    folderStack.setThumbnails(thumbs, totalCount)
                                                }
                                            }
                                        }
                                    } else {
                                        folderStack.visibility = View.GONE
                                        img.visibility = View.VISIBLE
                                        img.setImageResource(android.R.drawable.ic_menu_gallery)
                                        img.setColorFilter(Color.GRAY)

                                        // Async Load Thumbnail
                                        lifecycleScope.launch(Dispatchers.IO) {
                                            val bmp = ProjectManager.loadThumbnail(this@MainActivity, file)
                                            withContext(Dispatchers.Main) {
                                                if (bmp != null && !bmp.isRecycled && img.tag == targetTag) {
                                                    img.setImageBitmap(bmp)
                                                    img.clearColorFilter()
                                                    img.scaleType = ImageView.ScaleType.CENTER_CROP
                                                }
                                            }
                                        }
                                    }

                                    holder.itemView.setOnClickListener {
                                        if (isSubFolder) {
                                            val intent = Intent(this@MainActivity, RecentActivity::class.java).apply {
                                                putExtra("FOLDER_PATH", file.absolutePath)
                                            }
                                            startActivity(intent)
                                        } else {
                                            openProject(file)
                                        }
                                    }

                                    holder.itemView.setOnLongClickListener {
                                        val options = arrayOf("Rename Project", "Delete Project")
                                        android.app.AlertDialog.Builder(this@MainActivity)
                                            .setTitle(name)
                                            .setItems(options) { _, which ->
                                                when (which) {
                                                    0 -> { // Rename
                                                        val input = android.widget.EditText(this@MainActivity).apply {
                                                            setText(name)
                                                        }
                                                        android.app.AlertDialog.Builder(this@MainActivity)
                                                            .setTitle("Rename Project")
                                                            .setView(input)
                                                            .setPositiveButton("Rename") { dialogInterface, whichButton ->
                                                                val newName = input.text.toString().trim()
                                                                if (newName.isNotEmpty() && newName != name) {
                                                                    if (ProjectManager.renameFile(file, newName)) {
                                                                        Toast.makeText(this@MainActivity, "Project Renamed", Toast.LENGTH_SHORT).show()
                                                                        setupRecentProjects()
                                                                    } else {
                                                                        Toast.makeText(this@MainActivity, "Failed to rename", Toast.LENGTH_SHORT).show()
                                                                    }
                                                                }
                                                            }
                                                            .setNegativeButton("Cancel", null)
                                                            .show()
                                                    }
                                                    1 -> { // Delete
                                                        android.app.AlertDialog.Builder(this@MainActivity)
                                                            .setTitle("Delete Project")
                                                            .setMessage("Are you sure you want to permanently delete '$name'? This action cannot be undone.")
                                                            .setPositiveButton("Delete") { _, _ ->
                                                                lifecycleScope.launch(Dispatchers.IO) {
                                                                    ProjectManager.deleteProjectFolder(this@MainActivity, file)
                                                                    withContext(Dispatchers.Main) {
                                                                        Toast.makeText(this@MainActivity, "Project Deleted", Toast.LENGTH_SHORT).show()
                                                                        setupRecentProjects()
                                                                    }
                                                                }
                                                            }
                                                            .setNegativeButton("Cancel", null)
                                                            .show()
                                                    }
                                                }
                                            }
                                            .show()
                                        true
                                    }
                                }
                            }
                        }

                        override fun getItemCount(): Int {
                            var count = projects.size
                            if (showSavingCard) count++
                            count++ // For View All
                            return count
                        }
                    }
                } else {
                    binding.tvRecentLabel.visibility = View.GONE
                    binding.recentRecycler.visibility = View.GONE
                }
            }
        }
    }

    private fun openProject(file: File) {
        if (file.isFile && file.extension == "atd") {
            // It's an .atd file. Let's extract it to a folder in the private working directory!
            val privateRoot = getExternalFilesDir("Projects") ?: File(filesDir, "Projects")
            var projName = file.nameWithoutExtension
            var targetFolder = File(privateRoot, projName)
            var counter = 1
            while (targetFolder.exists()) {
                projName = "${file.nameWithoutExtension}_$counter"
                targetFolder = File(privateRoot, projName)
                counter++
            }
            targetFolder.mkdirs()

            val success = ProjectManager.unzipProjectFolder(file, targetFolder)
            if (success) {
                val intent = Intent(this, EditorActivity::class.java).apply {
                    putExtra("PROJECT_PATH", targetFolder.absolutePath)
                }
                startActivity(intent)
            } else {
                Toast.makeText(this, "Failed to import .atd project", Toast.LENGTH_SHORT).show()
            }
        } else {
            val intent = Intent(this, EditorActivity::class.java).apply {
                putExtra("PROJECT_PATH", file.absolutePath)
            }
            startActivity(intent)
        }
    }

    private fun openEditorWithImage(uri: Uri) {
        // Show loading immediately
        binding.loadingOverlay.visibility = View.VISIBLE

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                // We need to get dimensions first to set canvas size
                val options = android.graphics.BitmapFactory.Options().apply {
                    inJustDecodeBounds = true
                }
                contentResolver.openInputStream(uri)?.use {
                    android.graphics.BitmapFactory.decodeStream(it, null, options)
                }

                val width = options.outWidth
                val height = options.outHeight

                withContext(Dispatchers.Main) {
                    if (width > 0 && height > 0) {
                        val intent = Intent(this@MainActivity, EditorActivity::class.java).apply {
                            putExtra("CANVAS_WIDTH", width)
                            putExtra("CANVAS_HEIGHT", height)
                            putExtra("CANVAS_COLOR", Color.TRANSPARENT)
                            putExtra("IMAGE_URI", uri.toString())
                        }
                        startActivity(intent)
                        // Slight delay to allow transition, then hide
                        binding.root.postDelayed({
                            binding.loadingOverlay.visibility = View.GONE
                        }, 1000)
                    } else {
                        binding.loadingOverlay.visibility = View.GONE
                        Toast.makeText(this@MainActivity, "Failed to load image dimensions", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    binding.loadingOverlay.visibility = View.GONE
                    Toast.makeText(this@MainActivity, "Failed to process image", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun checkFirstRun() {
        val prefs = getSharedPreferences("app_prefs", MODE_PRIVATE)
        val isFirstRun = prefs.getBoolean("is_first_run", true)
        if (isFirstRun) {
            AlertDialog.Builder(this)
                .setTitle("Unduh Model AI")
                .setMessage("Model 'Inpaint Model (LaMa)' dan 'Bubble & Text Detector' diperlukan untuk memunculkan fitur AI pada aplikasi. Apakah Anda ingin mengunduhnya sekarang?")
                .setPositiveButton("Yes") { dialog, _ ->
                    prefs.edit().putBoolean("is_first_run", false).apply()
                    dialog.dismiss()
                    val intent = Intent(this, SettingsActivity::class.java).apply {
                        putExtra("AUTO_DOWNLOAD", true)
                    }
                    startActivity(intent)
                }
                .setNegativeButton("No") { dialog, _ ->
                    prefs.edit().putBoolean("is_first_run", false).apply()
                    dialog.dismiss()
                }
                .setCancelable(false)
                .show()
        }
    }

    private fun showColorPickerDialog(initialColor: Int, onColorSelected: (Int) -> Unit) {
        ColorPickerHelper.showColorPickerDialog(this, initialColor, onColorSelected)
    }

    private fun showNewProjectDialog() {
        val dialogBinding = DialogNewProjectBinding.inflate(LayoutInflater.from(this))

        val dialog = AlertDialog.Builder(this)
            .setView(dialogBinding.root)
            .create()

        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        // Ratio Buttons Logic
        dialogBinding.btnRatio11.setOnClickListener {
            dialogBinding.etWidth.setText("1080")
            dialogBinding.etHeight.setText("1080")
        }
        dialogBinding.btnRatio916.setOnClickListener {
            dialogBinding.etWidth.setText("1080")
            dialogBinding.etHeight.setText("1920")
        }
        dialogBinding.btnRatio169.setOnClickListener {
            dialogBinding.etWidth.setText("1920")
            dialogBinding.etHeight.setText("1080")
        }
         dialogBinding.btnRatio34.setOnClickListener {
            dialogBinding.etWidth.setText("3000")
            dialogBinding.etHeight.setText("4000")
        }

        // Color Logic
        var selectedColor = Color.WHITE
        var isTransparent = false

        dialogBinding.viewColorPreview.background = GradientDrawable().apply { setColor(selectedColor); setStroke(com.astral.typer.utils.ThemeUtils.getDimensionFromAttr(this@MainActivity, com.astral.typer.R.attr.appInputBorderWidth).toInt(), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@MainActivity, com.astral.typer.R.attr.appInputBorderColor)); cornerRadius = 0f }
        dialogBinding.viewColorPreview.setOnClickListener {
            if (!isTransparent) {
                showColorPickerDialog(selectedColor) { newColor ->
                    selectedColor = newColor
                    dialogBinding.viewColorPreview.background = GradientDrawable().apply { setColor(newColor); setStroke(com.astral.typer.utils.ThemeUtils.getDimensionFromAttr(this@MainActivity, com.astral.typer.R.attr.appInputBorderWidth).toInt(), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@MainActivity, com.astral.typer.R.attr.appInputBorderColor)); cornerRadius = 0f }
                }
            }
        }

        dialogBinding.cbTransparent.setOnCheckedChangeListener { _, isChecked ->
            isTransparent = isChecked
            dialogBinding.viewColorPreview.alpha = if (isChecked) 0.2f else 1.0f
            dialogBinding.viewColorPreview.isEnabled = !isChecked
        }

        dialogBinding.btnCreate.setOnClickListener {
            val widthStr = dialogBinding.etWidth.text.toString()
            val heightStr = dialogBinding.etHeight.text.toString()

            if (widthStr.isNotEmpty() && heightStr.isNotEmpty()) {
                val width = widthStr.toInt()
                val height = heightStr.toInt()

                // Pass config to Editor
                val intent = Intent(this, EditorActivity::class.java).apply {
                    putExtra("CANVAS_WIDTH", width)
                    putExtra("CANVAS_HEIGHT", height)
                    putExtra("CANVAS_COLOR", if (isTransparent) Color.TRANSPARENT else selectedColor)
                }
                startActivity(intent)
                dialog.dismiss()
            } else {
                Toast.makeText(this, "Invalid dimensions", Toast.LENGTH_SHORT).show()
            }
        }

        dialog.show()
    }
}
