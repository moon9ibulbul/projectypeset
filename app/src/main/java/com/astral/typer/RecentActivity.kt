package com.astral.typer

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.*
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.view.ActionMode
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.astral.typer.utils.ProjectManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class RecentActivity : AppCompatActivity() {

    companion object {
        private var pendingMoveFiles: List<File> = emptyList()
        private var activeRecentInstances: Int = 0

        fun isMoveModeActive(): Boolean = pendingMoveFiles.isNotEmpty()
    }

    private lateinit var recyclerView: RecyclerView
    private lateinit var adapter: RecentGridAdapter
    private var actionMode: ActionMode? = null
    private var currentFolder: File? = null

    private val importImageLauncher = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) {
            importImagesToFolder(uris)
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
        super.onCreate(savedInstanceState)
        activeRecentInstances++
        setContentView(R.layout.activity_recent)

        val folderPath = intent.getStringExtra("FOLDER_PATH")
        if (folderPath != null) {
            currentFolder = File(folderPath)
            title = currentFolder?.name
        }

        setSupportActionBar(findViewById(R.id.toolbar))
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        recyclerView = findViewById(R.id.recyclerView)
        recyclerView.layoutManager = GridLayoutManager(this, 3)

        adapter = RecentGridAdapter(
            onItemClick = { file ->
                if (actionMode != null) {
                    toggleSelection(file)
                } else if (isMoveModeActive()) {
                    val isSubFolder = file.isDirectory && !ProjectManager.isProjectDirectory(this@RecentActivity, file)
                    if (isSubFolder) {
                        openFolder(file)
                    } else {
                        Toast.makeText(this@RecentActivity, "Open a folder or tap Paste to move here", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    val isSubFolder = file.isDirectory && !ProjectManager.isProjectDirectory(this@RecentActivity, file)
                    if (isSubFolder) {
                        openFolder(file)
                    } else {
                        openProject(file)
                    }
                }
            },
            onItemLongClick = { file ->
                if (isMoveModeActive()) return@RecentGridAdapter
                if (actionMode == null) {
                    actionMode = startSupportActionMode(actionModeCallback)
                }
                toggleSelection(file)
            }
        )
        recyclerView.adapter = adapter
    }

    override fun onResume() {
        super.onResume()
        updateMoveModeUi()
        loadProjects()
    }

    override fun onStop() {
        super.onStop()
        if (isFinishing && activeRecentInstances <= 1) {
            pendingMoveFiles = emptyList()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        activeRecentInstances = (activeRecentInstances - 1).coerceAtLeast(0)
        if (activeRecentInstances == 0) {
            pendingMoveFiles = emptyList()
        }
    }

    private fun updateMoveModeUi() {
        val baseTitle = currentFolder?.name ?: "Saved Projects"
        if (isMoveModeActive()) {
            val count = pendingMoveFiles.size
            supportActionBar?.title = if (currentFolder != null) baseTitle else "Move ($count)"
            supportActionBar?.subtitle = if (currentFolder != null) "Move $count ${if (count == 1) "item" else "items"} here" else "Open a folder or tap Paste"
        } else {
            supportActionBar?.title = baseTitle
            supportActionBar?.subtitle = null
        }
        invalidateOptionsMenu()
    }

    private fun pastePendingMoveFiles() {
        val filesToMove = pendingMoveFiles.toList()
        if (filesToMove.isEmpty()) {
            updateMoveModeUi()
            return
        }
        val targetDir = currentFolder
        lifecycleScope.launch(Dispatchers.IO) {
            val movedCount = ProjectManager.moveProjects(this@RecentActivity, filesToMove, targetDir)
            withContext(Dispatchers.Main) {
                pendingMoveFiles = emptyList()
                updateMoveModeUi()
                loadProjects()
                val msg = if (movedCount > 0) {
                    "Moved $movedCount ${if (movedCount == 1) "item" else "items"}"
                } else {
                    "No items moved (already in this folder)"
                }
                Toast.makeText(this@RecentActivity, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun loadProjects() {
        lifecycleScope.launch(Dispatchers.IO) {
            val projects = ProjectManager.getRecentProjects(this@RecentActivity, currentFolder)
            withContext(Dispatchers.Main) {
                adapter.submitList(projects)
            }
        }
    }

    private fun openProject(file: File) {
        val intent = Intent(this, EditorActivity::class.java).apply {
            putExtra("PROJECT_PATH", file.absolutePath)
        }
        startActivity(intent)
    }

    private fun openFolder(file: File) {
        val intent = Intent(this, RecentActivity::class.java).apply {
            putExtra("FOLDER_PATH", file.absolutePath)
        }
        startActivity(intent)
    }

    private fun toggleSelection(file: File) {
        adapter.toggleSelection(file)
        val count = adapter.selectedItems.size
        if (count == 0) {
            actionMode?.finish()
        } else {
            actionMode?.title = "$count Selected"
            // Update menu visibility if needed
            actionMode?.invalidate()
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.recent_menu, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        val moving = isMoveModeActive()
        val isFolder = currentFolder != null

        val addItem = menu.findItem(R.id.action_add)
        addItem?.isVisible = !moving
        getThemedDrawable(android.R.drawable.ic_menu_add, 20)?.let { addItem?.icon = it }

        val renameItem = menu.findItem(R.id.action_rename)
        renameItem?.isVisible = !moving && isFolder
        getThemedDrawable(R.drawable.ic_square_pen, 20)?.let { renameItem?.icon = it }

        val exportPdfItem = menu.findItem(R.id.action_export_pdf)
        exportPdfItem?.isVisible = !moving && isFolder
        getThemedDrawable(android.R.drawable.ic_menu_save, 20)?.let { exportPdfItem?.icon = it }

        val multiExportItem = menu.findItem(R.id.action_multi_export)
        multiExportItem?.isVisible = !moving && isFolder
        getThemedDrawable(R.drawable.ic_multi_export, 20)?.let { multiExportItem?.icon = it }

        val autoInpaintItem = menu.findItem(R.id.action_auto_inpaint)
        autoInpaintItem?.isVisible = !moving && isFolder
        getThemedDrawable(R.drawable.ic_magic_wand, 20)?.let { autoInpaintItem?.icon = it }

        val pasteItem = menu.findItem(R.id.action_paste)
        pasteItem?.isVisible = moving
        getThemedDrawable(R.drawable.ic_content_paste, 20)?.let { pasteItem?.icon = it }

        val cancelMoveItem = menu.findItem(R.id.action_cancel_move)
        cancelMoveItem?.isVisible = moving
        getThemedDrawable(R.drawable.ic_close, 20)?.let { cancelMoveItem?.icon = it }

        compactToolbarMenu()
        return true
    }

    private fun compactToolbarMenu() {
        val toolbar = findViewById<androidx.appcompat.widget.Toolbar>(R.id.toolbar) ?: return
        val density = resources.displayMetrics.density
        val compactItemWidth = (36 * density).toInt()
        val compactPadH = (4 * density).toInt()
        toolbar.post {
            for (i in 0 until toolbar.childCount) {
                val menuView = toolbar.getChildAt(i) as? androidx.appcompat.widget.ActionMenuView ?: continue
                for (j in 0 until menuView.childCount) {
                    val child = menuView.getChildAt(j)
                    child.minimumWidth = compactItemWidth
                    if (child is TextView) {
                        child.minWidth = compactItemWidth
                    }
                    child.setPadding(compactPadH, child.paddingTop, compactPadH, child.paddingBottom)
                    child.layoutParams?.let { lp ->
                        lp.width = compactItemWidth
                        child.layoutParams = lp
                    }
                }
            }
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            android.R.id.home -> {
                finish()
                return true
            }
            R.id.action_paste -> {
                pastePendingMoveFiles()
                return true
            }
            R.id.action_cancel_move -> {
                pendingMoveFiles = emptyList()
                updateMoveModeUi()
                Toast.makeText(this, "Move cancelled", Toast.LENGTH_SHORT).show()
                return true
            }
            R.id.action_add -> {
                if (currentFolder == null) {
                    showAddFolderDialog()
                } else {
                    importImageLauncher.launch("image/*")
                }
                return true
            }
            R.id.action_rename -> {
                showRenameFolderDialog()
                return true
            }
            R.id.action_export_pdf -> {
                exportFolderToPdf()
                return true
            }
            R.id.action_multi_export -> {
                currentFolder?.let { folder ->
                    showMultiExportFormatDialog(listOf(folder))
                }
                return true
            }
            R.id.action_auto_inpaint -> {
                val folder = currentFolder
                if (folder != null) {
                    val selectedProjects = adapter.selectedItems.filter {
                        it.name.endsWith(".atd") || ProjectManager.isProjectDirectory(this@RecentActivity, it)
                    }
                    if (selectedProjects.isNotEmpty()) {
                        showAutoInpaintEngineDialog(selectedProjects = selectedProjects, folders = emptyList())
                    } else {
                        showAutoInpaintEngineDialog(selectedProjects = emptyList(), folders = listOf(folder))
                    }
                }
                return true
            }
        }
        return super.onOptionsItemSelected(item)
    }

    private fun showAddFolderDialog() {
        val input = android.widget.EditText(this)
        input.hint = "Folder Name"
        android.app.AlertDialog.Builder(this)
            .setTitle("New Folder")
            .setView(input)
            .setPositiveButton("Create") { _, _ ->
                val name = input.text.toString()
                if (name.isNotBlank()) {
                    ProjectManager.createFolder(this, currentFolder, name)
                    loadProjects()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showRenameSelectedItemDialog(mode: ActionMode) {
        val file = adapter.selectedItems.firstOrNull() ?: return
        val currentName = if (file.isDirectory) file.name else file.nameWithoutExtension
        val input = android.widget.EditText(this).apply {
            setText(currentName)
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Rename Project")
            .setView(input)
            .setPositiveButton("Rename") { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isNotEmpty()) {
                    if (ProjectManager.renameFile(file, newName)) {
                        Toast.makeText(this@RecentActivity, "Renamed to $newName", Toast.LENGTH_SHORT).show()
                        mode.finish()
                        loadProjects()
                    } else {
                        Toast.makeText(this@RecentActivity, "Failed to rename", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showRenameFolderDialog() {
        val folder = currentFolder ?: return
        val input = android.widget.EditText(this)
        input.setText(folder.name)
        android.app.AlertDialog.Builder(this)
            .setTitle("Rename Folder")
            .setView(input)
            .setPositiveButton("Rename") { _, _ ->
                val name = input.text.toString()
                if (name.isNotBlank()) {
                    if (ProjectManager.renameFile(folder, name)) {
                        title = name
                        currentFolder = File(folder.parentFile, name)
                        loadProjects()
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun getFileNameWithoutExtension(uri: Uri): String {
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
        val rawName = result?.trim().orEmpty()
        val dotIndex = rawName.lastIndexOf('.')
        val baseName = if (dotIndex > 0) rawName.substring(0, dotIndex) else rawName
        val sanitized = baseName.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
        return if (sanitized.isNotEmpty()) sanitized else "Image_${System.currentTimeMillis()}"
    }

    private fun resolveUniqueProjectName(baseName: String, folder: File?, usedNames: MutableSet<String>): String {
        var candidate = baseName
        var suffix = 1
        while (true) {
            val key = candidate.lowercase()
            val existsOnDisk = folder != null && (
                File(folder, candidate).exists() || File(folder, "$candidate.atd").exists()
            )
            if (!usedNames.contains(key) && !existsOnDisk) {
                usedNames.add(key)
                return candidate
            }
            candidate = "${baseName}_$suffix"
            suffix++
        }
    }

    private fun importImagesToFolder(uris: List<Uri>) {
        val total = uris.size
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_import_loading, null)
        val progressBar = dialogView.findViewById<android.widget.ProgressBar>(R.id.importProgressBar)
        val tvStatus = dialogView.findViewById<TextView>(R.id.tvImportStatus)
        progressBar.max = total
        progressBar.progress = 0
        tvStatus.text = if (total > 1) "Importing image 1/$total..." else "Importing image..."

        val dialog = android.app.AlertDialog.Builder(this)
            .setView(dialogView)
            .setCancelable(false)
            .create()
        dialog.show()

        lifecycleScope.launch(Dispatchers.IO) {
            var importedCount = 0
            val usedNames = mutableSetOf<String>()
            val folder = currentFolder

            for ((index, uri) in uris.withIndex()) {
                withContext(Dispatchers.Main) {
                    progressBar.progress = index + 1
                    tvStatus.text = if (total > 1) {
                        "Importing image ${index + 1}/$total..."
                    } else {
                        "Importing image..."
                    }
                }
                try {
                    val bitmap = contentResolver.openInputStream(uri)?.use { inputStream ->
                        android.graphics.BitmapFactory.decodeStream(inputStream)
                    }
                    if (bitmap != null) {
                        try {
                            val baseName = getFileNameWithoutExtension(uri)
                            val uniqueName = resolveUniqueProjectName(baseName, folder, usedNames)
                            ProjectManager.saveProject(
                                this@RecentActivity,
                                emptyList(),
                                bitmap.width,
                                bitmap.height,
                                Color.TRANSPARENT,
                                bitmap,
                                uniqueName,
                                bitmap,
                                folder?.name
                            )
                            importedCount++
                        } finally {
                            if (!bitmap.isRecycled) {
                                bitmap.recycle()
                            }
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            withContext(Dispatchers.Main) {
                dialog.dismiss()
                loadProjects()
                val msg = if (importedCount == 1) {
                    "Imported 1 image"
                } else {
                    "Imported $importedCount images"
                }
                android.widget.Toast.makeText(this@RecentActivity, msg, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun exportFolderToPdf() {
        val folder = currentFolder ?: return
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_import_loading, null)
        val progressBar = dialogView.findViewById<android.widget.ProgressBar>(R.id.importProgressBar)
        val tvStatus = dialogView.findViewById<TextView>(R.id.tvImportStatus)
        tvStatus.text = "Exporting PDF..."

        val dialog = android.app.AlertDialog.Builder(this)
            .setView(dialogView)
            .setCancelable(false)
            .create()
        dialog.show()

        lifecycleScope.launch(Dispatchers.IO) {
            val settingsPrefs = getSharedPreferences("settings_prefs", MODE_PRIVATE)
            val pdfQuality = settingsPrefs.getInt("pdf_quality", 90)

            val tempPdf = File(cacheDir, "export_temp.pdf")
            val success = ProjectManager.exportFolderToPdf(this@RecentActivity, folder, tempPdf, pdfQuality) { current, total ->
                runOnUiThread {
                    progressBar.max = total
                    progressBar.progress = current
                    tvStatus.text = "Processing page $current/$total..."
                }
            }

            if (success) {
                val fileName = "${folder.name}.pdf"
                var savedPath = ""

                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    val contentValues = android.content.ContentValues().apply {
                        put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                        put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
                        put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "Documents/AstralTyper")
                    }
                    val uri = contentResolver.insert(android.provider.MediaStore.Files.getContentUri("external"), contentValues)
                    if (uri != null) {
                        contentResolver.openOutputStream(uri)?.use { output ->
                            tempPdf.inputStream().use { input -> input.copyTo(output) }
                        }
                        savedPath = "Documents/AstralTyper/$fileName"
                    }
                } else {
                    val publicDir = File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOCUMENTS), "AstralTyper")
                    if (!publicDir.exists()) publicDir.mkdirs()
                    val targetFile = File(publicDir, fileName)
                    tempPdf.copyTo(targetFile, true)
                    savedPath = targetFile.absolutePath
                }

                withContext(Dispatchers.Main) {
                    dialog.dismiss()
                    Toast.makeText(this@RecentActivity, "PDF Exported to $savedPath", Toast.LENGTH_LONG).show()
                }
            } else {
                withContext(Dispatchers.Main) {
                    dialog.dismiss()
                    Toast.makeText(this@RecentActivity, "Failed to export PDF", Toast.LENGTH_SHORT).show()
                }
            }
            tempPdf.delete()
        }
    }

    private fun exportMultipleFoldersToPdf(folders: List<File>) {
        if (folders.isEmpty()) return
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_import_loading, null)
        val progressBar = dialogView.findViewById<android.widget.ProgressBar>(R.id.importProgressBar)
        val tvStatus = dialogView.findViewById<TextView>(R.id.tvImportStatus)

        val dialog = android.app.AlertDialog.Builder(this)
            .setView(dialogView)
            .setCancelable(false)
            .create()
        dialog.show()

        lifecycleScope.launch(Dispatchers.IO) {
            val settingsPrefs = getSharedPreferences("settings_prefs", MODE_PRIVATE)
            val pdfQuality = settingsPrefs.getInt("pdf_quality", 90)

            val successPaths = mutableListOf<String>()
            var failedCount = 0

            for ((folderIndex, folder) in folders.withIndex()) {
                val folderNum = folderIndex + 1
                val totalFolders = folders.size

                withContext(Dispatchers.Main) {
                    tvStatus.text = "Exporting Folder $folderNum/$totalFolders: ${folder.name}..."
                    progressBar.progress = 0
                }

                val tempPdf = File(cacheDir, "export_temp_${folder.name}.pdf")
                val success = ProjectManager.exportFolderToPdf(this@RecentActivity, folder, tempPdf, pdfQuality) { current, total ->
                    runOnUiThread {
                        progressBar.max = total
                        progressBar.progress = current
                        tvStatus.text = "Folder $folderNum/$totalFolders: ${folder.name}\nProcessing page $current/$total..."
                    }
                }

                if (success) {
                    val fileName = "${folder.name}.pdf"
                    var savedPath = ""

                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        val contentValues = android.content.ContentValues().apply {
                            put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                            put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
                            put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "Documents/AstralTyper")
                        }
                        val uri = contentResolver.insert(android.provider.MediaStore.Files.getContentUri("external"), contentValues)
                        if (uri != null) {
                            contentResolver.openOutputStream(uri)?.use { output ->
                                tempPdf.inputStream().use { input -> input.copyTo(output) }
                            }
                            savedPath = "Documents/AstralTyper/$fileName"
                        }
                    } else {
                        val publicDir = File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOCUMENTS), "AstralTyper")
                        if (!publicDir.exists()) publicDir.mkdirs()
                        val targetFile = File(publicDir, fileName)
                        tempPdf.copyTo(targetFile, true)
                        savedPath = targetFile.absolutePath
                    }

                    if (savedPath.isNotEmpty()) {
                        successPaths.add(savedPath)
                    } else {
                        failedCount++
                    }
                } else {
                    failedCount++
                }
                tempPdf.delete()
            }

            withContext(Dispatchers.Main) {
                dialog.dismiss()
                if (successPaths.isNotEmpty()) {
                    if (failedCount == 0) {
                        Toast.makeText(this@RecentActivity, "Exported ${successPaths.size} PDFs successfully!", Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(this@RecentActivity, "Exported ${successPaths.size} PDFs successfully, $failedCount failed.", Toast.LENGTH_LONG).show()
                    }
                } else {
                    Toast.makeText(this@RecentActivity, "Failed to export PDFs", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun showAutoInpaintEngineDialog(selectedProjects: List<File>, folders: List<File>) {
        if (selectedProjects.isEmpty() && folders.isEmpty()) return

        val bubbleProcessor = com.astral.typer.utils.BubbleDetectorProcessor(this)
        if (!bubbleProcessor.isModelAvailable()) {
            Toast.makeText(this, "Text Detector Model is not downloaded. Please download it in Settings.", Toast.LENGTH_LONG).show()
            return
        }

        val options = arrayOf("Auto Inpaint (Hybrid)", "Auto Inpaint (LaMa)", "Auto Inpaint (Solid Fill)")
        android.app.AlertDialog.Builder(this)
            .setTitle("Select Auto Inpaint Engine")
            .setItems(options) { _, which ->
                val (engine, engineName) = when (which) {
                    0 -> Pair(com.astral.typer.utils.InpaintManager.Engine.HYBRID, "Hybrid")
                    1 -> Pair(com.astral.typer.utils.InpaintManager.Engine.LAMA, "LaMa")
                    else -> Pair(com.astral.typer.utils.InpaintManager.Engine.SMART_SOLID, "Solid Fill")
                }

                if (engine == com.astral.typer.utils.InpaintManager.Engine.LAMA) {
                    val lamaProcessor = com.astral.typer.utils.LaMaProcessor(this)
                    if (!lamaProcessor.isModelAvailable()) {
                        Toast.makeText(this, "LaMa Model is not downloaded. Please download it in Settings.", Toast.LENGTH_LONG).show()
                        return@setItems
                    }
                }

                confirmAndRunAutoInpaint(selectedProjects, folders, engine, engineName)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmAndRunAutoInpaint(
        selectedProjects: List<File>,
        folders: List<File>,
        engine: com.astral.typer.utils.InpaintManager.Engine,
        engineName: String
    ) {
        val title = "Auto Inpaint ($engineName)"
        val message = if (selectedProjects.isNotEmpty()) {
            if (selectedProjects.size == 1) {
                "Run Auto Detect Text + Inpainting ($engineName) on selected image '${selectedProjects[0].name}'?"
            } else {
                "Run Auto Detect Text + Inpainting ($engineName) on ${selectedProjects.size} selected images?"
            }
        } else if (folders.size == 1) {
            "Run Auto Detect Text + Inpainting ($engineName) on all images in folder '${folders[0].name}'?"
        } else {
            "Run Auto Detect Text + Inpainting ($engineName) on all images across ${folders.size} folders?"
        }

        android.app.AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("Start") { _, _ ->
                runAutoInpaint(selectedProjects, folders, engine, engineName)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun runAutoInpaint(
        selectedProjects: List<File>,
        folders: List<File>,
        engine: com.astral.typer.utils.InpaintManager.Engine,
        engineName: String
    ) {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_import_loading, null)
        val progressBar = dialogView.findViewById<android.widget.ProgressBar>(R.id.importProgressBar)
        val tvStatus = dialogView.findViewById<TextView>(R.id.tvImportStatus)
        tvStatus.text = "Initializing Auto Inpaint ($engineName)..."

        val dialog = android.app.AlertDialog.Builder(this)
            .setView(dialogView)
            .setCancelable(false)
            .create()
        dialog.show()

        lifecycleScope.launch(Dispatchers.IO) {
            val bubbleProcessor = com.astral.typer.utils.BubbleDetectorProcessor(this@RecentActivity)
            val inpaintManager = com.astral.typer.utils.InpaintManager(this@RecentActivity)

            var totalProjectsProcessed = 0
            var totalProjectsCount = 0

            if (selectedProjects.isNotEmpty()) {
                val isInsideFolder = currentFolder != null
                val (processed, total) = ProjectManager.autoInpaintProjects(
                    this@RecentActivity,
                    selectedProjects,
                    bubbleProcessor,
                    inpaintManager,
                    engine,
                    keepMaskLayer = isInsideFolder
                ) { current, totalCount, currentName ->
                    runOnUiThread {
                        progressBar.max = totalCount
                        progressBar.progress = current
                        tvStatus.text = "Processing $current/$totalCount: $currentName..."
                    }
                }
                totalProjectsProcessed = processed
                totalProjectsCount = total
            } else {
                for ((folderIndex, folder) in folders.withIndex()) {
                    val folderNum = folderIndex + 1
                    val totalFolders = folders.size

                    val (processed, total) = ProjectManager.autoInpaintFolder(
                        this@RecentActivity,
                        folder,
                        bubbleProcessor,
                        inpaintManager,
                        engine,
                        keepMaskLayer = true
                    ) { current, folderTotal, currentName ->
                        runOnUiThread {
                            progressBar.max = folderTotal
                            progressBar.progress = current
                            val prefix = if (totalFolders > 1) "Folder $folderNum/$totalFolders: ${folder.name}\n" else ""
                            tvStatus.text = "${prefix}Processing $current/$folderTotal: $currentName..."
                        }
                    }
                    totalProjectsProcessed += processed
                    totalProjectsCount += total
                }
            }

            withContext(Dispatchers.Main) {
                dialog.dismiss()
                loadProjects()
                Toast.makeText(
                    this@RecentActivity,
                    "Auto Inpaint ($engineName) complete ($totalProjectsProcessed/$totalProjectsCount processed)",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun getThemedDrawable(resId: Int, sizeDp: Int = 24): android.graphics.drawable.Drawable? {
        val drawable = androidx.core.content.ContextCompat.getDrawable(this, resId)?.mutate() ?: return null
        val tintColor = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this, R.attr.appIconTint)
        androidx.core.graphics.drawable.DrawableCompat.setTint(drawable, tintColor)
        if (sizeDp == 24) return drawable
        val sizePx = (sizeDp * resources.displayMetrics.density).toInt().coerceAtLeast(1)
        return object : android.graphics.drawable.DrawableWrapper(drawable) {
            override fun getIntrinsicWidth(): Int = sizePx
            override fun getIntrinsicHeight(): Int = sizePx
        }
    }

    private fun applyActionModeTheme() {
        val surfaceColor = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this, R.attr.appSurfaceColor)
        val textColor = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this, R.attr.appTextColorPrimary)
        val iconTint = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this, R.attr.appIconTint)
        val density = resources.displayMetrics.density
        val compactItemWidth = (36 * density).toInt()
        val compactPadH = (4 * density).toInt()
        window.decorView.post {
            val actionModeBar = findViewById<View>(androidx.appcompat.R.id.action_mode_bar)
            actionModeBar?.setBackgroundColor(surfaceColor)
            val closeBtn = findViewById<android.widget.ImageView>(androidx.appcompat.R.id.action_mode_close_button)
            closeBtn?.setColorFilter(iconTint, android.graphics.PorterDuff.Mode.SRC_IN)
            if (actionModeBar is android.view.ViewGroup) {
                fun styleChildren(group: android.view.ViewGroup) {
                    val isMenuContainer = group is androidx.appcompat.widget.ActionMenuView
                    for (i in 0 until group.childCount) {
                        when (val child = group.getChildAt(i)) {
                            is TextView -> {
                                child.setTextColor(textColor)
                                if (isMenuContainer) {
                                    child.minWidth = compactItemWidth
                                    child.minimumWidth = compactItemWidth
                                    child.setPadding(compactPadH, child.paddingTop, compactPadH, child.paddingBottom)
                                    child.layoutParams?.let { lp ->
                                        lp.width = compactItemWidth
                                        child.layoutParams = lp
                                    }
                                } else {
                                    child.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f)
                                }
                            }
                            is android.widget.ImageView -> {
                                child.setColorFilter(iconTint, android.graphics.PorterDuff.Mode.SRC_IN)
                                if (isMenuContainer) {
                                    child.minimumWidth = compactItemWidth
                                    child.setPadding(compactPadH, child.paddingTop, compactPadH, child.paddingBottom)
                                }
                            }
                            is android.view.ViewGroup -> styleChildren(child)
                        }
                    }
                }
                styleChildren(actionModeBar)
            }
        }
    }

    private val actionModeCallback = object : ActionMode.Callback {
        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            val renameItem = menu.add(0, 4, 0, "Rename")
            renameItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
            getThemedDrawable(R.drawable.ic_square_pen, 20)?.let { renameItem.setIcon(it) }

            val moveItem = menu.add(0, 6, 0, "Move")
            moveItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
            getThemedDrawable(R.drawable.ic_move_item, 20)?.let { moveItem.setIcon(it) }

            val autoInpaintItem = menu.add(0, 5, 0, "Auto Inpaint")
            autoInpaintItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
            getThemedDrawable(R.drawable.ic_magic_wand, 20)?.let { autoInpaintItem.setIcon(it) }

            val shareItem = menu.add(0, 1, 0, "Share")
            shareItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
            getThemedDrawable(android.R.drawable.ic_menu_share, 20)?.let { shareItem.setIcon(it) }

            val multiExportItem = menu.add(0, 7, 0, "Multi Export")
            multiExportItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
            getThemedDrawable(R.drawable.ic_multi_export, 20)?.let { multiExportItem.setIcon(it) }

            val exportPdfItem = menu.add(0, 3, 0, "Export to PDF")
            exportPdfItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
            getThemedDrawable(android.R.drawable.ic_menu_save, 20)?.let { exportPdfItem.setIcon(it) }

            val removeItem = menu.add(0, 2, 0, "Remove")
            removeItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
            getThemedDrawable(R.drawable.ic_trash, 20)?.let { removeItem.setIcon(it) }

            applyActionModeTheme()
            return true
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
            val selectedFiles = adapter.selectedItems
            val allFolders = selectedFiles.isNotEmpty() && selectedFiles.all { it.isDirectory && !ProjectManager.isProjectDirectory(this@RecentActivity, it) }
            val allProjects = selectedFiles.isNotEmpty() && selectedFiles.all { it.name.endsWith(".atd") || ProjectManager.isProjectDirectory(this@RecentActivity, it) }
            menu.findItem(3)?.isVisible = allFolders
            menu.findItem(4)?.isVisible = selectedFiles.size == 1
            menu.findItem(5)?.isVisible = allFolders || allProjects
            menu.findItem(6)?.isVisible = selectedFiles.isNotEmpty()
            menu.findItem(7)?.isVisible = selectedFiles.isNotEmpty()
            applyActionModeTheme()
            return true
        }

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            return when (item.itemId) {
                1 -> { // Share
                    shareSelectedProjects()
                    mode.finish()
                    true
                }
                2 -> { // Remove
                    val filesToRemove = adapter.selectedItems.toList()
                    mode.finish()
                    confirmRemoveSelectedProjects(filesToRemove)
                    true
                }
                3 -> { // Export to PDF
                    val selectedFolders = adapter.selectedItems.filter { it.isDirectory && !ProjectManager.isProjectDirectory(this@RecentActivity, it) }
                    exportMultipleFoldersToPdf(selectedFolders)
                    mode.finish()
                    true
                }
                4 -> { // Rename
                    showRenameSelectedItemDialog(mode)
                    true
                }
                5 -> { // Auto Inpaint
                    val selectedProjects = adapter.selectedItems.filter { it.name.endsWith(".atd") || ProjectManager.isProjectDirectory(this@RecentActivity, it) }
                    val selectedFolders = adapter.selectedItems.filter { it.isDirectory && !ProjectManager.isProjectDirectory(this@RecentActivity, it) }
                    mode.finish()
                    if (selectedProjects.isNotEmpty()) {
                        showAutoInpaintEngineDialog(selectedProjects = selectedProjects, folders = emptyList())
                    } else if (selectedFolders.isNotEmpty()) {
                        showAutoInpaintEngineDialog(selectedProjects = emptyList(), folders = selectedFolders)
                    }
                    true
                }
                6 -> { // Move
                    pendingMoveFiles = adapter.selectedItems.toList()
                    mode.finish()
                    updateMoveModeUi()
                    true
                }
                7 -> { // Multi Export (PNG / JPG / WEBP)
                    val targets = adapter.selectedItems.toList()
                    mode.finish()
                    showMultiExportFormatDialog(targets)
                    true
                }
                else -> false
            }
        }

        override fun onDestroyActionMode(mode: ActionMode) {
            adapter.clearSelection()
            actionMode = null
        }
    }

    private fun showMultiExportFormatDialog(targets: List<File>) {
        if (targets.isEmpty()) return
        val formats = arrayOf("PNG", "JPG", "WEBP")
        android.app.AlertDialog.Builder(this)
            .setTitle("Multi Export Format")
            .setItems(formats) { _, which ->
                runMultiExport(targets, formats[which])
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun runMultiExport(targets: List<File>, formatStr: String) {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_import_loading, null)
        val progressBar = dialogView.findViewById<android.widget.ProgressBar>(R.id.importProgressBar)
        val tvStatus = dialogView.findViewById<TextView>(R.id.tvImportStatus)
        progressBar.isIndeterminate = false
        progressBar.progress = 0
        tvStatus.text = "Preparing $formatStr export..."

        val dialog = android.app.AlertDialog.Builder(this)
            .setView(dialogView)
            .setCancelable(false)
            .create()
        dialog.show()

        lifecycleScope.launch(Dispatchers.IO) {
            // Expand folders into their contained project files
            val exportQueue = mutableListOf<Pair<File, String?>>()
            for (target in targets) {
                val isSubFolder = target.isDirectory && !ProjectManager.isProjectDirectory(this@RecentActivity, target)
                if (isSubFolder) {
                    val folderProjects = ProjectManager.getRecentProjects(this@RecentActivity, target).filter { f ->
                        f.name.endsWith(".atd") || (f.isDirectory && ProjectManager.isProjectDirectory(this@RecentActivity, f))
                    }
                    for (proj in folderProjects) {
                        exportQueue.add(Pair(proj, target.name))
                    }
                } else {
                    exportQueue.add(Pair(target, currentFolder?.name))
                }
            }

            if (exportQueue.isEmpty()) {
                withContext(Dispatchers.Main) {
                    dialog.dismiss()
                    Toast.makeText(this@RecentActivity, "No projects found to export", Toast.LENGTH_SHORT).show()
                }
                return@launch
            }

            val total = exportQueue.size
            var exportedCount = 0
            withContext(Dispatchers.Main) {
                progressBar.max = total
                progressBar.progress = 0
            }

            for ((index, entry) in exportQueue.withIndex()) {
                val (projectFile, subFolderName) = entry
                val displayName = if (projectFile.isDirectory) projectFile.name else projectFile.nameWithoutExtension
                withContext(Dispatchers.Main) {
                    progressBar.progress = index
                    tvStatus.text = "Exporting $formatStr (${index + 1}/$total):\n$displayName..."
                }
                if (ProjectManager.exportProjectToImage(this@RecentActivity, projectFile, formatStr, subFolderName)) {
                    exportedCount++
                }
                withContext(Dispatchers.Main) {
                    progressBar.progress = index + 1
                }
            }

            withContext(Dispatchers.Main) {
                dialog.dismiss()
                if (exportedCount > 0) {
                    val msg = "Exported $exportedCount/$total $formatStr ${if (exportedCount == 1) "image" else "images"} to Pictures/AstralTyper"
                    Toast.makeText(this@RecentActivity, msg, Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(this@RecentActivity, "Failed to export images", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun shareSelectedProjects() {
        val files = adapter.selectedItems.toList()
        if (files.isEmpty()) return

        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_import_loading, null)
        val tvStatus = dialogView.findViewById<TextView>(R.id.tvImportStatus)
        val progressBar = dialogView.findViewById<android.widget.ProgressBar>(R.id.importProgressBar)
        tvStatus.text = "Preparing files for export..."
        progressBar.isIndeterminate = true

        val dialog = android.app.AlertDialog.Builder(this)
            .setView(dialogView)
            .setCancelable(false)
            .create()

        dialog.show()

        lifecycleScope.launch(Dispatchers.IO) {
            val uris = ArrayList<Uri>()
            val tempDir = File(cacheDir, "share_temp")
            if (tempDir.exists()) tempDir.deleteRecursively()
            tempDir.mkdirs()

            for (file in files) {
                try {
                    val isProjectFolder = file.isDirectory && ProjectManager.isProjectDirectory(this@RecentActivity, file)
                    if (isProjectFolder) {
                        // Compile/Zip to .atd for sharing
                        val zipFile = File(tempDir, "${file.name}.atd")
                        if (ProjectManager.zipProjectFolder(file, zipFile)) {
                            uris.add(FileProvider.getUriForFile(this@RecentActivity, "${packageName}.provider", zipFile))
                        }
                    } else if (file.isDirectory) {
                        // It's a sub-folder directory, zip it as .zip
                        val zipFile = File(tempDir, "${file.name}.zip")
                        if (ProjectManager.zipProjectFolder(file, zipFile)) {
                            uris.add(FileProvider.getUriForFile(this@RecentActivity, "${packageName}.provider", zipFile))
                        }
                    } else {
                        uris.add(FileProvider.getUriForFile(this@RecentActivity, "${packageName}.provider", file))
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            withContext(Dispatchers.Main) {
                dialog.dismiss()
                if (uris.isNotEmpty()) {
                    val options = arrayOf("Share to App", "Save to Device (Downloads/AstralTyper)")
                    android.app.AlertDialog.Builder(this@RecentActivity)
                        .setTitle("Export / Share")
                        .setItems(options) { _, which ->
                            if (which == 0) {
                                val intent = Intent().apply {
                                    if (uris.size == 1) {
                                        action = Intent.ACTION_SEND
                                        putExtra(Intent.EXTRA_STREAM, uris[0])
                                    } else {
                                        action = Intent.ACTION_SEND_MULTIPLE
                                        putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                                    }
                                    type = "application/zip"
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                startActivity(Intent.createChooser(intent, "Share Projects"))
                            } else {
                                saveProjectsToDownloads(files)
                            }
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                } else {
                    Toast.makeText(this@RecentActivity, "Failed to prepare export files", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun saveProjectsToDownloads(files: List<File>) {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_import_loading, null)
        val tvStatus = dialogView.findViewById<TextView>(R.id.tvImportStatus)
        val progressBar = dialogView.findViewById<android.widget.ProgressBar>(R.id.importProgressBar)
        tvStatus.text = "Saving to Downloads/AstralTyper..."
        progressBar.isIndeterminate = true

        val dialog = android.app.AlertDialog.Builder(this)
            .setView(dialogView)
            .setCancelable(false)
            .create()

        dialog.show()

        lifecycleScope.launch(Dispatchers.IO) {
            var savedCount = 0
            val downloadsDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
            val targetDir = File(downloadsDir, "AstralTyper")
            if (!targetDir.exists()) {
                targetDir.mkdirs()
            }

            for (file in files) {
                try {
                    val isProjectFolder = file.isDirectory && ProjectManager.isProjectDirectory(this@RecentActivity, file)
                    val outFileName = if (isProjectFolder) {
                        "${file.name}.atd"
                    } else if (file.isDirectory) {
                        "${file.name}.zip"
                    } else {
                        file.name
                    }

                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        val resolver = contentResolver
                        val contentValues = android.content.ContentValues().apply {
                            put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, outFileName)
                            put(android.provider.MediaStore.MediaColumns.MIME_TYPE, if (outFileName.endsWith(".atd")) "application/x-atd" else "application/zip")
                            put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "${android.os.Environment.DIRECTORY_DOWNLOADS}/AstralTyper")
                        }
                        val uri = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues)
                        if (uri != null) {
                            var success = false
                            if (file.isDirectory) {
                                val tempZip = File(cacheDir, outFileName)
                                if (ProjectManager.zipProjectFolder(file, tempZip)) {
                                    resolver.openOutputStream(uri)?.use { os ->
                                        tempZip.inputStream().use { isStream ->
                                            isStream.copyTo(os)
                                        }
                                    }
                                    tempZip.delete()
                                    success = true
                                }
                            } else {
                                resolver.openOutputStream(uri)?.use { os ->
                                    file.inputStream().use { isStream ->
                                        isStream.copyTo(os)
                                    }
                                }
                                success = true
                            }
                            if (success) savedCount++
                        }
                    } else {
                        val destFile = File(targetDir, outFileName)
                        var success = false
                        if (file.isDirectory) {
                            success = ProjectManager.zipProjectFolder(file, destFile)
                        } else {
                            file.copyTo(destFile, overwrite = true)
                            success = true
                        }
                        if (success) savedCount++
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            withContext(Dispatchers.Main) {
                dialog.dismiss()
                if (savedCount > 0) {
                    Toast.makeText(this@RecentActivity, "Saved $savedCount file(s) to Downloads/AstralTyper", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(this@RecentActivity, "Failed to save to Downloads/AstralTyper", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun confirmRemoveSelectedProjects(files: List<File>) {
        if (files.isEmpty()) return

        val message = if (files.size == 1) {
            "Are you sure you want to permanently delete this project? This action cannot be undone."
        } else {
            "Are you sure you want to permanently delete these ${files.size} projects? This action cannot be undone."
        }

        android.app.AlertDialog.Builder(this)
            .setTitle("Delete Project")
            .setMessage(message)
            .setPositiveButton("Delete") { _, _ -> removeSelectedProjects(files) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun removeSelectedProjects(files: List<File>) {
        var deletedCount = 0

        lifecycleScope.launch(Dispatchers.IO) {
            files.forEach { file ->
                if (ProjectManager.deleteProjectFolder(this@RecentActivity, file)) {
                    deletedCount++
                }
            }
            withContext(Dispatchers.Main) {
                Toast.makeText(this@RecentActivity, "Removed $deletedCount projects", Toast.LENGTH_SHORT).show()
                loadProjects()
            }
        }
    }

    // Inner Adapter Class
    inner class RecentGridAdapter(
        private val onItemClick: (File) -> Unit,
        private val onItemLongClick: (File) -> Unit
    ) : RecyclerView.Adapter<RecentGridAdapter.ViewHolder>() {

        private var items = listOf<File>()
        val selectedItems = mutableSetOf<File>()

        fun submitList(newItems: List<File>) {
            items = newItems
            notifyDataSetChanged()
        }

        fun toggleSelection(file: File) {
            if (selectedItems.contains(file)) {
                selectedItems.remove(file)
            } else {
                selectedItems.add(file)
            }
            notifyDataSetChanged()
        }

        fun clearSelection() {
            selectedItems.clear()
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.item_recent_grid, parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val file = items[position]
            holder.bind(file, selectedItems.contains(file))
        }

        override fun getItemCount() = items.size

        inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            private val nameText: TextView = itemView.findViewById(R.id.projectName)
            private val selectionOverlay: View = itemView.findViewById(R.id.selectionOverlay)
            private val checkIcon: View = itemView.findViewById(R.id.checkIcon)
            private val previewImage: ImageView = itemView.findViewById(R.id.projectPreview)
            private val folderStackPreview: com.astral.typer.views.FolderStackThumbnailView =
                itemView.findViewById(R.id.folderStackPreview)

            fun bind(file: File, isSelected: Boolean) {
                nameText.text = if (file.isDirectory) file.name else file.nameWithoutExtension

                selectionOverlay.visibility = if (isSelected) View.VISIBLE else View.GONE
                checkIcon.visibility = if (isSelected) View.VISIBLE else View.GONE

                // Tag guard against ViewHolder recycling
                val targetTag = file.absolutePath
                previewImage.tag = targetTag
                folderStackPreview.tag = targetTag
                val isSubFolder = file.isDirectory && !ProjectManager.isProjectDirectory(this@RecentActivity, file)

                if (isSubFolder) {
                    previewImage.visibility = View.INVISIBLE
                    folderStackPreview.visibility = View.VISIBLE
                    folderStackPreview.clearThumbnails()

                    lifecycleScope.launch(Dispatchers.IO) {
                        val (thumbs, totalCount) = ProjectManager.loadFolderThumbnails(this@RecentActivity, file, 4)
                        withContext(Dispatchers.Main) {
                            if (folderStackPreview.tag == targetTag) {
                                folderStackPreview.setThumbnails(thumbs, totalCount)
                            }
                        }
                    }
                } else {
                    folderStackPreview.visibility = View.GONE
                    previewImage.visibility = View.VISIBLE

                    // Fast path: synchronous LruCache hit
                    val memCached = ProjectManager.getCachedThumbnail(file, isFolder = false)
                    if (memCached != null) {
                        previewImage.setImageBitmap(memCached)
                        previewImage.clearColorFilter()
                        previewImage.scaleType = ImageView.ScaleType.CENTER_CROP
                    } else {
                        previewImage.setImageResource(android.R.drawable.ic_menu_gallery)
                        previewImage.setColorFilter(Color.DKGRAY)

                        lifecycleScope.launch(Dispatchers.IO) {
                            val bmp = ProjectManager.loadThumbnail(this@RecentActivity, file)
                            withContext(Dispatchers.Main) {
                                if (bmp != null && !bmp.isRecycled && previewImage.tag == targetTag) {
                                    previewImage.setImageBitmap(bmp)
                                    previewImage.clearColorFilter()
                                    previewImage.scaleType = ImageView.ScaleType.CENTER_CROP
                                }
                            }
                        }
                    }
                }

                itemView.setOnClickListener { onItemClick(file) }
                itemView.setOnLongClickListener {
                    onItemLongClick(file)
                    true
                }
            }
        }
    }
}
