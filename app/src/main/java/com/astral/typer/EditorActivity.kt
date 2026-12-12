package com.astral.typer

import android.content.Context
import android.content.Intent
import java.io.File
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.Layout
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.TextWatcher
import android.text.style.AlignmentSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.astral.typer.databinding.ActivityEditorBinding
import com.astral.typer.models.Layer
import com.astral.typer.models.TextLayer
import com.astral.typer.models.ShapeLayer
import com.astral.typer.models.StylableLayer
import com.astral.typer.models.TextEffectType
import com.astral.typer.utils.ColorPickerHelper
import com.astral.typer.utils.CustomTypefaceSpan
import com.astral.typer.utils.FontManager
import com.astral.typer.utils.StrokeSpan
import com.astral.typer.views.AstralCanvasView
import android.widget.GridLayout
import com.astral.typer.utils.StyleManager
import com.astral.typer.utils.InpaintManager
import com.astral.typer.utils.ProjectManager
import com.astral.typer.models.ImageLayer
import android.graphics.BitmapFactory
import android.widget.ImageView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.isActive
import androidx.lifecycle.lifecycleScope

enum class InpaintSelectionMode {
    TOUCH, LASSO, MAGIC_WAND, SMART_SELECT_TEXT
}

class EditorActivity : AppCompatActivity() {

    private lateinit var binding: ActivityEditorBinding
    private lateinit var canvasView: AstralCanvasView

    private var activeEditText: EditText? = null
    private val MENU_HEIGHT_DP = 180
    private var currentMenuType: String? = null
        set(value) {
            field = value
            updateBottomMenuHighlight()
        }
    private var currentThemeName: String = ""

    private var currentProjectName: String? = null
    private var parentFolderName: String? = null

    private var isInpaintMode = false
    private var isGradationOptionsExpanded = false
    private var btnApplyInpaint: android.widget.Button? = null
    private var btnApplyCut: android.widget.Button? = null
    private lateinit var inpaintManager: InpaintManager
    private lateinit var bubbleProcessor: com.astral.typer.utils.BubbleDetectorProcessor

    // Style Rearrange & Folder Selection
    private var isStyleRearrangeMode = false
    private var selectedStyleFolderId: String? = "ALL" // "ALL", "UNASSIGNED", or folder.id
    private val layerAppliedStyleMap = java.util.WeakHashMap<TextLayer, StyleManager.StyleModel>()
    private var selectedSfxPresetFolderId: String = "ALL" // "ALL", "UNASSIGNED", or folder.id

    // Typer
    private var typerAdapter: TyperTextAdapter? = null
    private var typerTextLines: List<String> = emptyList()
    private var isTyperSmartReshapeEnabled: Boolean = true
    private var typerPopup: android.widget.PopupWindow? = null
    private var loadingDialog: android.app.Dialog? = null
    private var isProjectLoadedSuccessfully = true
    private var autosaveTimerJob: kotlinx.coroutines.Job? = null

    private val importTxtLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let {
            try {
                contentResolver.openInputStream(it)?.use { stream ->
                    val text = stream.bufferedReader().use { reader -> reader.readText() }
                    val lines = text.lines().filter { line -> line.isNotBlank() }
                    updateTyperList(lines)
                }
            } catch (e: Exception) {
                Toast.makeText(this, "Failed to load text", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val loadRawLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let {
            try {
                contentResolver.openInputStream(it)?.use { inputStream ->
                    val bitmap = android.graphics.BitmapFactory.decodeStream(inputStream)
                    if (bitmap != null) {
                        canvasView.setRawPanelImage(bitmap)
                        sidebarBinding.layoutRawControls.visibility = View.VISIBLE
                        Toast.makeText(this, "RAW Panel Loaded!", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                Toast.makeText(this, "Failed to load RAW panel", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val importFontLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let {
            if (FontManager.importFont(this, it)) {
                Toast.makeText(this, "Font Imported!", Toast.LENGTH_SHORT).show()
                if (isFontPickerVisible) showFontPicker()
            } else {
                Toast.makeText(this, "Import Failed", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val addImageLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let {
            try {
                val inputStream = contentResolver.openInputStream(it)
                val bitmap = android.graphics.BitmapFactory.decodeStream(inputStream)
                if (bitmap != null) {
                     // We need a path for saving later.
                     // For now pass null, ProjectManager will save the bitmap to temp when saving.
                     canvasView.addImageLayer(bitmap, null)
                }
            } catch (e: Exception) {
                Toast.makeText(this, "Failed to load image", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val changeBaseImageLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let {
            try {
                // Cache raw imported image directly into session recovery background file
                try {
                    val recoveryImagesDir = java.io.File(cacheDir, "session_recovery/images")
                    if (!recoveryImagesDir.exists()) recoveryImagesDir.mkdirs()
                    val bgCacheFile = java.io.File(recoveryImagesDir, "background.png")
                    contentResolver.openInputStream(it)?.use { input ->
                        java.io.FileOutputStream(bgCacheFile).use { out -> input.copyTo(out) }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }

                val inputStream = contentResolver.openInputStream(it)
                val options = android.graphics.BitmapFactory.Options().apply {
                    inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
                }
                val bitmap = android.graphics.BitmapFactory.decodeStream(inputStream, null, options)
                if (bitmap != null) {
                    // The new base image may have a different size, so the canvas must follow it.
                    canvasView.setBackgroundImage(bitmap, resizeCanvas = true)
                    Toast.makeText(this, "Base image updated!", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Failed to decode image", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Toast.makeText(this, "Failed to load image", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private var isFontPickerVisible = false
    private lateinit var sidebarBinding: com.astral.typer.databinding.LayoutSidebarSaveBinding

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

        // Clear Undo history from previous sessions if any
        com.astral.typer.utils.UndoManager.clearMemory()

        binding = ActivityEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Initialize Loading Dialog
        loadingDialog = android.app.Dialog(this).apply {
            requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
            setContentView(android.widget.ProgressBar(context).apply {
                indeterminateTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            })
            window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
            setCancelable(false)
        }

        // Bind included sidebar
        // Use findViewById to ensure we get the View, avoiding Binding vs View ambiguity
        sidebarBinding = com.astral.typer.databinding.LayoutSidebarSaveBinding.bind(binding.root.findViewById(R.id.saveSidebar))

        if (com.astral.typer.utils.TempCanvasState.hasState()) {
            canvasView = AstralCanvasView(this)
            binding.canvasContainer.addView(canvasView)
            canvasView.initCanvas(com.astral.typer.utils.TempCanvasState.width, com.astral.typer.utils.TempCanvasState.height, com.astral.typer.utils.TempCanvasState.color)
            com.astral.typer.utils.TempCanvasState.background?.let {
                canvasView.setBackgroundImage(it)
                canvasView.isBackgroundModified = com.astral.typer.utils.TempCanvasState.isBackgroundModified
            }
            com.astral.typer.utils.TempCanvasState.layers?.let { canvasView.setLayers(it) }
            com.astral.typer.utils.TempCanvasState.clear()
            inpaintManager = InpaintManager(this)
            bubbleProcessor = com.astral.typer.utils.BubbleDetectorProcessor(this)
            setupCanvasListeners()
            setupBottomMenu()
            checkTyperAvailability()

            currentProjectName = com.astral.typer.utils.TempCanvasState.projectName
            parentFolderName = com.astral.typer.utils.TempCanvasState.parentFolder
        } else {
        // Setup Canvas
        // Check if loading a project
        val projectPath = intent.getStringExtra("PROJECT_PATH")

        canvasView = AstralCanvasView(this)
        binding.canvasContainer.addView(canvasView)

        if (projectPath != null) {
             val file = java.io.File(projectPath)
             val isSessionRecovery = intent.getBooleanExtra("IS_SESSION_RECOVERY", false)
             if (isSessionRecovery) {
                 currentProjectName = intent.getStringExtra("RECOVERY_PROJECT_NAME")
                 parentFolderName = intent.getStringExtra("RECOVERY_PARENT_FOLDER")
             } else {
                 currentProjectName = if (file.isDirectory) file.name else file.nameWithoutExtension
                 val parent = file.parentFile
                 if (parent != null && parent.name != "Project" && parent.name != "Projects") {
                     parentFolderName = parent.name
                 }
             }
             isProjectLoadedSuccessfully = false
             // Load Async
             lifecycleScope.launch(Dispatchers.IO) {
                 val result = ProjectManager.loadProject(this@EditorActivity, file)
                 withContext(Dispatchers.Main) {
                     when (result) {
                         is ProjectManager.LoadResult.Success -> {
                             loadProjectData(result.projectData, result.images)
                             isProjectLoadedSuccessfully = true
                         }
                         is ProjectManager.LoadResult.MissingAssets -> {
                             // Show warning
                             val missingFonts = result.missingFonts.joinToString("\n")
                             android.app.AlertDialog.Builder(this@EditorActivity)
                                 .setTitle("Missing Fonts")
                                 .setMessage("This project uses fonts that you haven't installed yet:\n$missingFonts\n\nPlease install these fonts first or tap Continue if you want to replace them with the default font.")
                                 .setPositiveButton("Continue") { _, _ ->
                                     // Proceed loading, but the layers will use default font since we can't load the custom one
                                     // In loadProjectData, we can handle logic to set default if font fails to load (which it already does essentially, but we want to be explicit)
                                     loadProjectData(result.projectData, result.images)
                                     isProjectLoadedSuccessfully = true
                                 }
                                 .setNegativeButton("Cancel") { _, _ ->
                                     finish()
                                 }
                                 .setCancelable(false)
                                 .show()
                         }
                         is ProjectManager.LoadResult.Error -> {
                             Toast.makeText(this@EditorActivity, "Failed to load project: ${result.message}", Toast.LENGTH_SHORT).show()
                             finish()
                         }
                     }
                 }
             }
        } else {
            val width = intent.getIntExtra("CANVAS_WIDTH", 1080)
            val height = intent.getIntExtra("CANVAS_HEIGHT", 1080)
            val color = intent.getIntExtra("CANVAS_COLOR", -1)
            val imageUriString = intent.getStringExtra("IMAGE_URI")

            canvasView.initCanvas(width, height, if (color == -1) Color.WHITE else color)

            val autoWatermark = getSharedPreferences("settings_prefs", MODE_PRIVATE).getBoolean("auto_watermark", false)
            if (autoWatermark && imageUriString == null) {
                addWatermarkLayer(true)
            }

            if (imageUriString != null) {
                binding.loadingOverlay.visibility = View.VISIBLE
                lifecycleScope.launch(Dispatchers.IO) {
                    try {
                        val uri = android.net.Uri.parse(imageUriString)

                        // Cache raw imported image directly into session recovery background file
                        try {
                            val recoveryImagesDir = java.io.File(cacheDir, "session_recovery/images")
                            if (!recoveryImagesDir.exists()) recoveryImagesDir.mkdirs()
                            val bgCacheFile = java.io.File(recoveryImagesDir, "background.png")
                            contentResolver.openInputStream(uri)?.use { input ->
                                java.io.FileOutputStream(bgCacheFile).use { out -> input.copyTo(out) }
                            }
                        } catch (e: Exception) {
                            e.printStackTrace()
                        }

                        val inputStream = contentResolver.openInputStream(uri)
                        val options = android.graphics.BitmapFactory.Options().apply {
                            inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
                        }
                        val bitmap = android.graphics.BitmapFactory.decodeStream(inputStream, null, options)
                        withContext(Dispatchers.Main) {
                            if (bitmap != null) {
                                canvasView.setBackgroundImage(bitmap)
                                val autoWatermarkImport = getSharedPreferences("settings_prefs", MODE_PRIVATE).getBoolean("auto_watermark", false)
                                if (autoWatermarkImport) {
                                    addWatermarkLayer(true)
                                }
                            } else {
                                Toast.makeText(this@EditorActivity, "Failed to decode image", Toast.LENGTH_SHORT).show()
                            }
                            binding.loadingOverlay.visibility = View.GONE
                        }
                    } catch (e: OutOfMemoryError) {
                        withContext(Dispatchers.Main) {
                            binding.loadingOverlay.visibility = View.GONE
                            Toast.makeText(this@EditorActivity, "Image too large for memory!", Toast.LENGTH_LONG).show()
                        }
                    } catch (e: Exception) {
                         withContext(Dispatchers.Main) {
                            binding.loadingOverlay.visibility = View.GONE
                            Toast.makeText(this@EditorActivity, "Failed to load image", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }
        }

        // Initialize InpaintManager
        inpaintManager = InpaintManager(this)

        // Init Bubble Processor
        bubbleProcessor = com.astral.typer.utils.BubbleDetectorProcessor(this)

        // Initialize StyleManager to load saved styles
        StyleManager.init(this)
        com.astral.typer.utils.WarpPresetManager.init(this)

        // Handle Back Press
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (canvasView.isCutCanvasMode) {
                    if (binding.cutCanvasControls.cutCanvasAspectPanel.visibility == View.VISIBLE) {
                        hideCutCanvasAspectPanel()
                    } else {
                        exitCutCanvasMode()
                    }
                    return
                }
                android.app.AlertDialog.Builder(this@EditorActivity)
                    .setTitle("Confirmation")
                    .setMessage("Do you want to go back to main menu?")
                    .setPositiveButton("Yes") { _, _ ->
                        ProjectManager.clearSessionRecovery(this@EditorActivity)
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                    .setNegativeButton("No", null)
                    .show()
            }
        })

        // Listeners
        setupCanvasListeners()
        setupBottomMenu()

        // Check for Typer Model
        checkTyperAvailability()
    }

    private fun checkTyperAvailability() {
        // Always visible
        binding.btnTopTyper.visibility = View.VISIBLE
    }

    private fun loadProjectData(proj: ProjectManager.ProjectData, images: Map<String, android.graphics.Bitmap>) {
         canvasView.initCanvas(proj.canvasWidth, proj.canvasHeight, proj.canvasColor)

         // Restore background
         if (images.containsKey("images/background.png")) {
             canvasView.setBackgroundImage(images["images/background.png"]!!)
             canvasView.isBackgroundModified = false
         } else if (images.containsKey("background.png")) {
             canvasView.setBackgroundImage(images["background.png"]!!)
             canvasView.isBackgroundModified = false
         } else if (images.containsKey("background")) {
             canvasView.setBackgroundImage(images["background"]!!)
             canvasView.isBackgroundModified = false
         }

         // Restore layers
         val restoredLayers = mutableListOf<Layer>()
         val availableFonts = FontManager.getStandardFonts(this) + FontManager.getCustomFonts(this)

         for (model in proj.layers) {
             val layer = ProjectManager.createLayerFromModel(model, images)
             if (layer != null) {
                 // Restore Font Typeface if TextLayer
                 if (layer is TextLayer && !model.fontPath.isNullOrEmpty()) {
                     val found = FontManager.findMatchingFont(availableFonts, model.fontPath)
                     if (found != null) {
                         layer.typeface = found.typeface ?: Typeface.DEFAULT
                         layer.fontPath = if (found.isCustom) found.path else found.name
                     } else {
                         layer.typeface = Typeface.DEFAULT
                     }
                     if (layer.erasePaths.any { it.points.isNotEmpty() }) {
                         val oldMask = layer.eraseMask
                         layer.rebuildEraseMask(null)
                         if (oldMask != null && oldMask !== layer.eraseMask && !oldMask.isRecycled) {
                             oldMask.recycle()
                         }
                     }
                 }
                 restoredLayers.add(layer)
             }
         }
         canvasView.setLayers(restoredLayers)

         val autoWatermark = getSharedPreferences("settings_prefs", MODE_PRIVATE).getBoolean("auto_watermark", false)
         if (autoWatermark && canvasView.getLayers().none { it.name == "Watermark" }) {
             addWatermarkLayer(true)
         }
    }

    override fun onResume() {
        super.onResume()
        val prefsTheme = getSharedPreferences("app_prefs", MODE_PRIVATE).getString("app_theme", "Light Grey") ?: "Light Grey"
        if (prefsTheme != currentThemeName) {
            com.astral.typer.utils.TempCanvasState.layers = canvasView.getLayers().toList()
            com.astral.typer.utils.TempCanvasState.background = canvasView.getBackgroundImage()
            com.astral.typer.utils.TempCanvasState.isBackgroundModified = canvasView.isBackgroundModified
            com.astral.typer.utils.TempCanvasState.width = canvasView.canvasWidth
            com.astral.typer.utils.TempCanvasState.height = canvasView.canvasHeight
            com.astral.typer.utils.TempCanvasState.color = canvasView.canvasColor
            com.astral.typer.utils.TempCanvasState.projectName = currentProjectName
            com.astral.typer.utils.TempCanvasState.parentFolder = parentFolderName
            recreate()
            currentThemeName = prefsTheme
        }
        if (::canvasView.isInitialized) {
            canvasView.refreshPerformancePreferences()
        }
        startAutosaveTimer()
    }

    override fun onPause() {
        super.onPause()
        stopAutosaveTimer()

        // 1. Session Recovery Auto-Draft (for low RAM recovery if OS kills activity)
        if (!isFinishing && isProjectLoadedSuccessfully && (canvasView.getLayers().isNotEmpty() || canvasView.isBackgroundModified || currentProjectName != null)) {
            val recoveryLayers = canvasView.getLayers().toMutableList()
            val recoveryProject = currentProjectName
            val recoveryParent = parentFolderName
            val recoveryBg = if (canvasView.isBackgroundModified) canvasView.getBackgroundImage() else null
            val recoveryW = canvasView.canvasWidth
            val recoveryH = canvasView.canvasHeight
            val recoveryColor = canvasView.canvasColor

            lifecycleScope.launch(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
                ProjectManager.saveSessionRecovery(
                    this@EditorActivity,
                    recoveryLayers,
                    recoveryW,
                    recoveryH,
                    recoveryColor,
                    recoveryBg,
                    recoveryProject,
                    recoveryParent
                )
            }
        }

        // 2. Auto Save
        performAutosave()
    }

    private fun startAutosaveTimer() {
        autosaveTimerJob?.cancel()
        val settingsPrefs = getSharedPreferences("settings_prefs", MODE_PRIVATE)
        val enableAutosave = settingsPrefs.getBoolean("enable_autosave", false)
        val intervalSeconds = if (settingsPrefs.contains("autosave_interval_seconds")) {
            settingsPrefs.getInt("autosave_interval_seconds", 0)
        } else {
            settingsPrefs.getInt("autosave_interval_minutes", 0) * 60
        }

        if (enableAutosave && intervalSeconds > 0) {
            autosaveTimerJob = lifecycleScope.launch {
                while (coroutineContext.isActive) {
                    kotlinx.coroutines.delay(intervalSeconds * 1000L)
                    performAutosave()
                }
            }
        }
    }

    private fun stopAutosaveTimer() {
        autosaveTimerJob?.cancel()
        autosaveTimerJob = null
    }

    private fun performAutosave() {
        val settingsPrefs = getSharedPreferences("settings_prefs", MODE_PRIVATE)
        val enableAutosave = settingsPrefs.getBoolean("enable_autosave", false)
        if (!enableAutosave || ProjectManager.isSaving) return

        val layersToSave = canvasView.getLayers().toMutableList()
        val sourceProject = currentProjectName
        val bgBitmap = if (canvasView.isBackgroundModified) canvasView.getBackgroundImage() else null
        val w = canvasView.canvasWidth
        val h = canvasView.canvasHeight

        val thumbW = 300
        val thumbScale = if (w > 0) thumbW.toFloat() / w.toFloat() else 1f
        val thumbnail = try {
            canvasView.renderToBitmap(thumbScale)
        } catch (e: Throwable) {
            e.printStackTrace()
            null
        }

        if (isProjectLoadedSuccessfully) {
            ProjectManager.isSaving = true
            Toast.makeText(this, "Menyimpan autosave...", Toast.LENGTH_SHORT).show()

            lifecycleScope.launch(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
                try {
                    val success = ProjectManager.saveProject(
                        this@EditorActivity,
                        layersToSave,
                        w,
                        h,
                        Color.WHITE,
                        bgBitmap,
                        "autosave",
                        thumbnail,
                        parentFolderName,
                        sourceProjectName = sourceProject
                    )
                    if (success) {
                        withContext(Dispatchers.Main) {
                            canvasView.isBackgroundModified = false
                        }
                    }
                } finally {
                    ProjectManager.isSaving = false
                    bgBitmap?.recycle()
                    thumbnail?.recycle()
                }
            }
        } else {
            bgBitmap?.recycle()
            thumbnail?.recycle()
        }
    }

    override fun onDestroy() {
        if (::binding.isInitialized) {
            binding.tvSaveStatusBadge.removeCallbacks(saveStatusHideRunnable)
            binding.tvSaveStatusBadge.animate().cancel()
        }
        super.onDestroy()
        inpaintManager.close()
        com.astral.typer.utils.UndoManager.clearMemory()
    }

    private fun setupCanvasListeners() {
        canvasView.onLayerSelectedListener = object : AstralCanvasView.OnLayerSelectedListener {
            override fun onLayerSelected(layer: Layer?) {
                // Show/Hide Cut Button
                if (layer is ImageLayer) {
                    binding.btnCut.visibility = View.VISIBLE
                } else {
                    binding.btnCut.visibility = View.GONE
                }

                if (layer != null) {
                    if (currentMenuType == "QUICK_EDIT") {
                        hidePropertyDetail()
                    }
                    // Ensure properties are updated/shown even if already selected
                    showPropertiesMenu()

                    // Refresh active menu if one is open to sync with new layer
                    currentMenuType?.let { type ->
                         if (binding.propertyDetailContainer.visibility == View.VISIBLE) {
                             when (type) {
                                 "FONT" -> showFontPicker()
                                 "COLOR" -> showColorPicker()
                                 "FORMAT" -> showFormatMenu()
                                 "EFFECT" -> showEffectMenu()
                                 "SPACING" -> showSpacingMenu()
                                 "STROKE" -> showStrokeMenu()
                                 "DOUBLE_STROKE" -> showDoubleStrokeMenu()
                                 "SHADOW" -> showShadowControls()
                                 "GRADATION" -> showGradationControls()
                                 "TEXTURE" -> showTextureMenu()
                                 "ERASE" -> showEraseMenu()
                                 "WARP" -> showWarpMenu()
                                 "PUPPET_WARP" -> showPuppetWarpMenu()
                                 "BRUSH" -> showBrushMenu()
                                 "OPACITY" -> showOpacityMenu()
                                 "STYLE" -> showStyleMenu()
                                 "PERSPECTIVE" -> showPerspectiveMenu()
                             }
                         }
                    }
                } else {
                    if (!isInpaintMode) {
                        showInsertMenu()
                    }
                    hidePropertyDetail()
                }
            }
        }

        canvasView.onBubbleClickListener = { bubble ->
            // User clicked a detected bubble
            if (typerAdapter != null) {
                val text = typerAdapter?.getSelectedText() ?: "Text"
                val style = typerAdapter?.getSelectedStyle()
                val rect = bubble.rect

                // Create Text Layer
                val layer = TextLayer(text)
                layer.isOval = false

                // Position centered on rect
                // The rect is in Global Coords. layer.x/y is global.
                layer.x = rect.centerX()
                layer.y = rect.centerY()

                // Apply Style
                if (style != null) {
                    layer.color = style.color
                    layer.fontSize = style.fontSize
                    // Load Font if needed
                    if (style.fontPath != null) {
                         val found = FontManager.findMatchingFont(this@EditorActivity, style.fontPath)

                         if (found != null) {
                             layer.typeface = found.typeface ?: Typeface.DEFAULT
                             layer.fontPath = if (found.isCustom) found.path else found.name
                         }
                    } else {
                        layer.typeface = Typeface.DEFAULT
                    }

                    layer.opacity = style.opacity
                    layer.shadowColor = style.shadowColor
                    layer.shadowRadius = style.shadowRadius
                    layer.shadowDx = style.shadowDx
                    layer.shadowDy = style.shadowDy
                    layer.isMotionShadow = style.isMotionShadow
                    layer.motionShadowAngle = style.motionAngle
                    layer.motionShadowDistance = style.motionDist
                    layer.motionShadowDx = style.motionDx
                    layer.motionShadowDy = style.motionDy
                    layer.motionShadowThickness = style.motionThickness
                    layer.motionShadowSmoothness = style.motionSmoothness
                    layer.motionShadowKernelSize = style.motionKernelSize
                    layer.shadowThickness = style.shadowThickness ?: 0f
                    layer.isGradient = style.isGradient
                    layer.gradientStartColor = style.gradientStart
                    layer.gradientEndColor = style.gradientEnd
                    layer.gradientAngle = style.gradientAngle
                    layer.hasMiddleColor = style.hasMiddleColor
                    layer.gradientMiddleColor = style.gradientMiddleColor
                    layer.isGradientText = style.isGradientText
                    layer.isGradientStroke1 = style.isGradientStroke1
                    layer.isGradientStroke2 = style.isGradientStroke2
                    layer.isGradientStroke3 = style.isGradientStroke3
                    layer.isGradientShadow = style.isGradientShadow
                    layer.strokeColor = style.strokeColor
                    layer.strokeWidth = style.strokeWidth
                    layer.doubleStrokeColor = style.doubleStrokeColor
                    layer.doubleStrokeWidth = style.doubleStrokeWidth
                    layer.tripleStrokeColor = style.tripleStrokeColor ?: Color.WHITE
                    layer.tripleStrokeWidth = style.tripleStrokeWidth ?: 0f
                    layer.letterSpacing = style.letterSpacing
                    layer.lineSpacing = style.lineSpacing
                    layer.textWeight = style.textWeight

                    // Formatting
                    layer.textAlign = if (style.textAlign >= 0 && style.textAlign < Layout.Alignment.values().size)
                        Layout.Alignment.values()[style.textAlign] else Layout.Alignment.ALIGN_CENTER
                    layer.isJustified = style.isJustified

                    if (style.isBold) layer.text.setSpan(StyleSpan(Typeface.BOLD), 0, layer.text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    if (style.isItalic) layer.text.setSpan(StyleSpan(Typeface.ITALIC), 0, layer.text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    if (style.isUnderline) layer.text.setSpan(UnderlineSpan(), 0, layer.text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    if (style.isStrike) layer.text.setSpan(StrikethroughSpan(), 0, layer.text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                } else {
                    layer.color = Color.BLACK
                    layer.textAlign = Layout.Alignment.ALIGN_CENTER
                    layer.fontSize = 100f
                }

                // Gunakan TyperLayoutSolver cerdas berbasis siluet intan/oval dan pemenggalan kata Indonesia
                // Jalankan di Dispatchers.Default untuk mencegah ANR di Main Thread pada device low-end
                val basePaint = android.text.TextPaint().apply {
                    textSize = layer.fontSize
                    typeface = layer.typeface
                    letterSpacing = layer.letterSpacing
                }

                lifecycleScope.launch(Dispatchers.Default) {
                    val layoutSolution = com.astral.typer.utils.TyperLayoutSolver.solveLayout(
                        rawText = text,
                        bubbleRect = rect,
                        isOval = bubble.isOval,
                        basePaint = basePaint,
                        minScale = 0.05f,
                        smartReshape = isTyperSmartReshapeEnabled
                    )

                    withContext(Dispatchers.Main) {
                        // Update teks yang sudah di-format / di-hyphenate rapi
                        if (layoutSolution.formattedText != text) {
                            layer.text = SpannableStringBuilder(layoutSolution.formattedText)
                            // Re-apply format spans jika style aktif
                            if (style != null) {
                                if (style.isBold) layer.text.setSpan(StyleSpan(Typeface.BOLD), 0, layer.text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                                if (style.isItalic) layer.text.setSpan(StyleSpan(Typeface.ITALIC), 0, layer.text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                                if (style.isUnderline) layer.text.setSpan(UnderlineSpan(), 0, layer.text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                                if (style.isStrike) layer.text.setSpan(StrikethroughSpan(), 0, layer.text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                            }
                        }

                        val finalScale = layoutSolution.scale
                        layer.boxWidth = layoutSolution.boxWidth / finalScale
                        layer.fontSize = basePaint.textSize
                        layer.scaleX = finalScale
                        layer.scaleY = finalScale
                        layer.isOval = false

                        // Save state before adding to allow step-by-step undo
                        com.astral.typer.utils.UndoManager.saveState(canvasView.getLayers())

                        canvasView.getLayers().add(layer)
                        canvasView.selectLayer(layer)

                        // Remove the bubble overlay
                        canvasView.removeDetectedBubble(bubble)

                        // Advance
                        typerAdapter?.advanceSelection()
                    }
                }
            }
        }

        canvasView.onLayerEditListener = object : AstralCanvasView.OnLayerEditListener {
            override fun onLayerDoubleTap(layer: Layer) {
                if (layer is TextLayer) {
                    if (currentMenuType == "QUICK_EDIT") return

                    // Open Quick Edit menu and focus input
                    showQuickEditMenu()
                    currentMenuType = "QUICK_EDIT"
                    // Delay focus slightly to ensure view is attached
                    binding.root.postDelayed({
                        val et = activeEditText
                        if (et != null) {
                            et.requestFocus()
                            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                            imm.showSoftInput(et, InputMethodManager.SHOW_IMPLICIT)
                        }
                    }, 300)
                } else if (layer is ImageLayer) {
                    val layerUnscaledWidth = layer.getWidth()
                    if (layerUnscaledWidth > 0f) {
                        val targetScale = canvasView.canvasWidth.toFloat() / layerUnscaledWidth
                        layer.scaleX = targetScale
                        layer.scaleY = targetScale
                        layer.x = canvasView.canvasWidth / 2f
                        canvasView.invalidate()
                    }
                }
            }
        }

        canvasView.onLayerUpdateListener = object : AstralCanvasView.OnLayerUpdateListener {
            override fun onLayerUpdate(layer: Layer) {
                if (binding.propertyDetailContainer.visibility == View.VISIBLE) {
                    // Update Size Tab Values if visible
                    val container = binding.propertyDetailContainer

                    // Rotate
                    container.findViewWithTag<TextView>("VAL_ROTATE")?.text = "${layer.rotation.toInt()}°"

                    // Box Scale
                    container.findViewWithTag<TextView>("VAL_BOX_SCALE")?.text = "${(layer.scale * 100).toInt()}%"

                    if (layer is TextLayer) {
                        // Text Size
                        container.findViewWithTag<TextView>("VAL_TEXT_SIZE")?.text = "${layer.fontSize.toInt()} pt"

                        // Box Width
                        val widthVal = layer.boxWidth ?: 0f
                        val widthStr = if (widthVal <= 0) "Auto" else "${widthVal.toInt()} pt"
                        container.findViewWithTag<TextView>("VAL_BOX_WIDTH")?.text = widthStr

                        // Real-time update cards jika tab Reshape sedang aktif dan terlihat
                        val reshapeLayout = container.findViewWithTag<LinearLayout>("RESHAPE_CARDS_LAYOUT")
                        if (reshapeLayout != null && reshapeLayout.isShown) {
                            populateReshapeCards(reshapeLayout, layer)
                        }
                    }
                }
            }
        }
    }

    /**
     * Inpaints the given mask regions one at a time.
     *
     * Every region is cropped out of the background, inpainted on its own, and stored in an
     * "Inpaint Mask" layer that covers only that region. Merging all mask marks into a single
     * union rectangle used to make the working area almost the whole canvas when the marks were
     * far apart (e.g. top and bottom of a 27,000 px canvas), which is what crashed mid-range
     * phones.
     */
    private fun performInpaint(
        regions: List<android.graphics.Rect>,
        cloudPrompt: String? = null,
        onSuccess: () -> Unit
    ) {
        val isCloudEngine = inpaintManager.isCloudEngine()
        val showInpaintProgress: (String) -> Unit = { message ->
            runOnUiThread {
                if (binding.loadingOverlay.visibility == View.VISIBLE) {
                    binding.tvLoadingProgress.visibility = View.VISIBLE
                    binding.tvLoadingProgress.text = message
                }
            }
        }
        val cloudStatus: ((Int, String) -> Unit)? = if (isCloudEngine) {
            val callback: (Int, String) -> Unit = { percent, _ ->
                showInpaintProgress("Inpainting: $percent%")
            }
            callback
        } else {
            null
        }

        val originalBitmap = canvasView.getBackgroundImage()
        if (originalBitmap == null) {
            Toast.makeText(this, "No image to inpaint", Toast.LENGTH_SHORT).show()
            return
        }

        val flattenMask = getSharedPreferences("settings_prefs", MODE_PRIVATE)
            .getBoolean("inpaint_flatten_mask", false)

        if (flattenMask) {
            // Flattening rewrites the whole background, so it still needs one full-canvas result.
            val bounds = canvasView.getInpaintMaskBounds()
            val maskBitmap = canvasView.getInpaintMask(bounds)
            if (canvasView.getPreInpaintOriginalBitmap() == null) {
                canvasView.setPreInpaintOriginalBitmap(originalBitmap.copy(android.graphics.Bitmap.Config.ARGB_8888, false))
            }
            // Save current state for Undo (Bitmap History)
            com.astral.typer.utils.UndoManager.saveBitmapState(originalBitmap)
            canvasView.saveInpaintMaskState()

            // Show Loading Overlay
            binding.tvLoadingProgress.visibility = View.GONE
            binding.tvLoadingProgress.text = ""
            binding.loadingOverlay.visibility = View.VISIBLE
            if (isCloudEngine) enterWaveSpeedHighlight()

            lifecycleScope.launch {
                val result = inpaintManager.inpaint(
                    originalBitmap = originalBitmap,
                    maskBitmap = maskBitmap,
                    bounds = bounds,
                    onProgress = { completed, total ->
                        if (total > 1) {
                            runOnUiThread {
                                if (binding.loadingOverlay.visibility == View.VISIBLE) {
                                    binding.tvLoadingProgress.visibility = View.VISIBLE
                                    binding.tvLoadingProgress.text = "Inpainting $completed/$total..."
                                }
                            }
                        }
                    },
                    prompt = cloudPrompt,
                    onStatus = cloudStatus
                )
                if (!maskBitmap.isRecycled) maskBitmap.recycle()
                withContext(Dispatchers.Main) {
                    if (isCloudEngine) exitWaveSpeedHighlight()
                    binding.tvLoadingProgress.visibility = View.GONE
                    binding.loadingOverlay.visibility = View.GONE
                    if (result != null) {
                        canvasView.setBackgroundImage(result)
                        val done: () -> Unit = {
                            Toast.makeText(this@EditorActivity, "Done", Toast.LENGTH_SHORT).show()
                            onSuccess()
                        }
                        if (isCloudEngine) canvasView.playInpaintReveal { done() } else done()
                    } else {
                        showInpaintError()
                    }
                }
            }
            return
        }

        // Save current layer state for Undo
        val layersSnapshot = canvasView.getLayers()
        com.astral.typer.utils.UndoManager.saveState(layersSnapshot)
        canvasView.saveInpaintMaskState()

        val existingMaskLayers = layersSnapshot.filterIsInstance<com.astral.typer.models.ImageLayer>()
            .filter { it.name == "Inpaint Mask" }
        val workRegions = if (regions.isEmpty()) listOf(canvasView.getInpaintMaskBounds()) else regions

        // Show Loading Overlay
        binding.tvLoadingProgress.visibility = View.GONE
        binding.tvLoadingProgress.text = ""
        binding.loadingOverlay.visibility = View.VISIBLE
        if (isCloudEngine) enterWaveSpeedHighlight()

        lifecycleScope.launch {
            val newMaskLayers = ArrayList<com.astral.typer.models.ImageLayer>()
            val replacedLayers = ArrayList<com.astral.typer.models.ImageLayer>()
            var processed = 0
            if (isCloudEngine) {
                // Wavespeed bills per run, so all painted areas are sent in as few batch
                // requests as the configured model allows instead of one request per region.
                val waveSpeedResults = inpaintManager.inpaintRegions(
                    regions = workRegions,
                    imageBounds = android.graphics.Rect(0, 0, originalBitmap.width, originalBitmap.height),
                    prompt = cloudPrompt.orEmpty(),
                    sourceProvider = { rect ->
                        withContext(Dispatchers.Main) {
                            buildInpaintSourceCrop(originalBitmap, rect, existingMaskLayers)
                        }
                    },
                    maskProvider = { rect ->
                        withContext(Dispatchers.Main) { canvasView.getInpaintMask(rect) }
                    },
                    onStatus = cloudStatus
                )
                for (index in waveSpeedResults.indices) {
                    val region = workRegions.getOrNull(index) ?: continue
                    val result = waveSpeedResults[index] ?: continue
                    processed++
                    withContext(Dispatchers.Main) {
                        if (binding.loadingOverlay.visibility == View.VISIBLE && workRegions.size > 1) {
                            binding.tvLoadingProgress.visibility = View.VISIBLE
                            binding.tvLoadingProgress.text = "Inpainting area $processed/${workRegions.size}..."
                        }
                    }
                    val layer = inpaintRegion(
                        originalBitmap,
                        region,
                        existingMaskLayers,
                        replacedLayers,
                        null,
                        null,
                        result
                    )
                    if (!result.isRecycled) result.recycle()
                    if (layer != null) newMaskLayers.add(layer)
                }
            }
            for (region in if (isCloudEngine) emptyList<android.graphics.Rect>() else workRegions) {
                processed++
                withContext(Dispatchers.Main) {
                    if (binding.loadingOverlay.visibility == View.VISIBLE) {
                        if (workRegions.size > 1) {
                            binding.tvLoadingProgress.visibility = View.VISIBLE
                            binding.tvLoadingProgress.text = "Inpainting area $processed/${workRegions.size}..."
                        } else {
                            binding.tvLoadingProgress.visibility = View.GONE
                            binding.tvLoadingProgress.text = ""
                        }
                    }
                }
                val layer = inpaintRegion(
                    originalBitmap,
                    region,
                    existingMaskLayers,
                    replacedLayers,
                    cloudPrompt,
                    cloudStatus
                )
                if (layer != null) newMaskLayers.add(layer)
            }

            withContext(Dispatchers.Main) {
                if (isCloudEngine) exitWaveSpeedHighlight()
                binding.tvLoadingProgress.visibility = View.GONE
                binding.loadingOverlay.visibility = View.GONE
                if (newMaskLayers.isEmpty()) {
                    com.astral.typer.utils.UndoManager.discardLastState()
                    showInpaintError()
                } else {
                    val currentLayers = canvasView.getLayers().toMutableList()
                    if (replacedLayers.isNotEmpty()) {
                        currentLayers.removeAll { layer -> replacedLayers.any { it === layer } }
                    }
                    // The inpaint folder stays the bottom-most block of the stack, and a fresh mask
                    // goes on top of that block instead of below the older masks.
                    currentLayers.addAll(inpaintGroupTopIndex(currentLayers), newMaskLayers)
                    canvasView.setLayers(currentLayers)
                    val done: () -> Unit = {
                        Toast.makeText(this@EditorActivity, "Done", Toast.LENGTH_SHORT).show()
                        onSuccess()
                    }
                    if (isCloudEngine) canvasView.playInpaintReveal { done() } else done()
                }
            }
        }
    }

    /**
     * Cloud AI engines need a prompt, so Apply first asks for one and then starts the inpaint pass.
     * Detection and automatic inpainting are intentionally not offered for these engines.
     */
    private fun startCloudInpaint(regions: List<android.graphics.Rect>) {
        val provider = InpaintManager.providerFor(inpaintManager.getEngine())
        if (provider == null) {
            performInpaint(regions) { canvasView.clearInpaintMask() }
            return
        }
        val client = com.astral.typer.utils.AiInpaintClient(this, provider)
        if (!client.isConfigured()) {
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(provider.displayName)
                .setMessage("Add your ${provider.displayName} API key and model ID in Settings > AI & Model Inpaint first.")
                .setPositiveButton("Open Settings") { _, _ ->
                    startActivity(Intent(this, SettingsActivity::class.java))
                }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }
        if (regions.isEmpty()) {
            Toast.makeText(this, "Paint or select the area to inpaint first", Toast.LENGTH_SHORT).show()
            return
        }

        val input = EditText(this).apply {
            hint = "Describe what should replace the selected area"
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            setHintTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary))
            background = androidx.core.content.ContextCompat.getDrawable(this@EditorActivity, R.drawable.bg_input_dynamic)
            textSize = 15f
            minLines = 3
            gravity = Gravity.TOP
            setText("Remove Text")
            setSelection(text.length)
            setPadding(dpToPx(12), dpToPx(10), dpToPx(12), dpToPx(10))
        }
        val inputContainer = FrameLayout(this).apply {
            setPadding(dpToPx(20), dpToPx(12), dpToPx(20), dpToPx(4))
            addView(input, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Enter Prompt")
            .setView(inputContainer)
            .setPositiveButton("Submit", null)
            .setNegativeButton("Cancel", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val prompt = input.text.toString().trim()
                if (prompt.isEmpty()) {
                    input.error = "Prompt is required"
                    return@setOnClickListener
                }
                dialog.dismiss()
                performInpaint(regions, cloudPrompt = prompt) {
                    canvasView.clearInpaintMask()
                }
            }
        }
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dialog.show()
        input.requestFocus()
    }

    /**
     * Starts the mask highlight for a cloud inpaint run and keeps the loading scrim light so the
     * animated areas stay visible underneath the progress text.
     */
    private fun enterWaveSpeedHighlight() {
        binding.loadingOverlay.background?.mutate()?.alpha = 0x2E
        canvasView.startInpaintProcessingHighlight()
    }

    private fun exitWaveSpeedHighlight() {
        canvasView.stopInpaintProcessingHighlight()
        binding.loadingOverlay.background?.mutate()?.alpha = 0x80
    }

    /** Shows the engine's own error message (e.g. an API rejection) instead of a generic toast. */
    private fun showInpaintError() {
        val message = inpaintManager.lastError
        if (message.isNullOrBlank()) {
            Toast.makeText(this, "Inpaint Failed: Check Logs", Toast.LENGTH_SHORT).show()
        } else {
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Inpaint failed")
                .setMessage(message)
                .setPositiveButton("OK", null)
                .show()
        }
        inpaintManager.clearLastError()
    }

    /** Insertion index just above the inpaint folder block, which is the stack's bottom block. */
    private fun inpaintGroupTopIndex(layers: List<com.astral.typer.models.Layer>): Int {
        val lastGroupIndex = layers.indexOfLast {
            it.groupId == com.astral.typer.models.Layer.INPAINT_GROUP_ID
        }
        return lastGroupIndex + 1
    }

    /**
     * Crops the canvas background for [rect] and paints earlier inpaint layers on top, so a pass
     * samples already cleaned content.
     */
    private fun buildInpaintSourceCrop(
        originalBitmap: android.graphics.Bitmap,
        rect: android.graphics.Rect,
        existingMaskLayers: List<com.astral.typer.models.ImageLayer>
    ): android.graphics.Bitmap? {
        val source = try {
            android.graphics.Bitmap.createBitmap(rect.width(), rect.height(), android.graphics.Bitmap.Config.ARGB_8888)
        } catch (e: OutOfMemoryError) {
            return null
        }
        val canvas = android.graphics.Canvas(source)
        canvas.drawBitmap(originalBitmap, -rect.left.toFloat(), -rect.top.toFloat(), null)
        canvas.save()
        canvas.translate(-rect.left.toFloat(), -rect.top.toFloat())
        for (layer in existingMaskLayers) {
            val wasVisible = layer.isVisible
            layer.isVisible = true
            layer.draw(canvas)
            layer.isVisible = wasVisible
        }
        canvas.restore()
        return source
    }

    /**
     * Inpaints one region and returns a mask layer covering only that region, or null on failure.
     *
     * @param replacedLayers receives earlier mask layers whose pixels were carried into the new
     * patch, so the caller can drop them without losing coverage.
     * @param precomputedResult optional engine result for this region (used by batched requests).
     */
    private suspend fun inpaintRegion(
        originalBitmap: android.graphics.Bitmap,
        region: android.graphics.Rect,
        existingMaskLayers: List<com.astral.typer.models.ImageLayer>,
        replacedLayers: MutableList<com.astral.typer.models.ImageLayer>,
        cloudPrompt: String? = null,
        cloudStatus: ((Int, String) -> Unit)? = null,
        precomputedResult: android.graphics.Bitmap? = null
    ): com.astral.typer.models.ImageLayer? {
        val rect = android.graphics.Rect(region)
        rect.left = rect.left.coerceIn(0, originalBitmap.width)
        rect.top = rect.top.coerceIn(0, originalBitmap.height)
        rect.right = rect.right.coerceIn(0, originalBitmap.width)
        rect.bottom = rect.bottom.coerceIn(0, originalBitmap.height)
        if (rect.isEmpty) return null

        val w = rect.width()
        val h = rect.height()

        val maskBitmap = withContext(Dispatchers.Main) { canvasView.getInpaintMask(rect) }

        // Crop only this region; a full-canvas source or result copy is what OOMs on big canvases.
        val regionSource = buildInpaintSourceCrop(originalBitmap, rect, existingMaskLayers) ?: run {
            if (!maskBitmap.isRecycled) maskBitmap.recycle()
            return null
        }

        var inpaintResult: android.graphics.Bitmap? = precomputedResult
        if (inpaintResult == null) {
            try {
                inpaintResult = inpaintManager.inpaint(
                    originalBitmap = regionSource,
                    maskBitmap = maskBitmap,
                    prompt = cloudPrompt,
                    onStatus = cloudStatus
                )
            } catch (e: Exception) {
                android.util.Log.e("EditorActivity", "Region inpaint failed", e)
            }
        }
        val inpainted = inpaintResult
        if (inpainted == null) {
            if (!maskBitmap.isRecycled) maskBitmap.recycle()
            if (!regionSource.isRecycled) regionSource.recycle()
            return null
        }

        val patch = try {
            android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        } catch (e: OutOfMemoryError) {
            if (inpainted !== regionSource && !regionSource.isRecycled) regionSource.recycle()
            if (!inpainted.isRecycled) inpainted.recycle()
            if (!maskBitmap.isRecycled) maskBitmap.recycle()
            return null
        }

        val patchCanvas = android.graphics.Canvas(patch)
        patchCanvas.drawColor(Color.TRANSPARENT)

        // Earlier mask layers fully inside this region become part of the patch first, so their
        // pixels outside the fresh mask survive even though the old layer is dropped afterwards.
        val carriedOver = ArrayList<com.astral.typer.models.ImageLayer>()
        for (layer in existingMaskLayers) {
            val halfW = layer.getWidth() * layer.scaleX / 2f
            val halfH = layer.getHeight() * layer.scaleY / 2f
            val layerBounds = android.graphics.Rect(
                Math.floor((layer.x - halfW).toDouble()).toInt(),
                Math.floor((layer.y - halfH).toDouble()).toInt(),
                Math.ceil((layer.x + halfW).toDouble()).toInt(),
                Math.ceil((layer.y + halfH).toDouble()).toInt()
            )
            if (!rect.contains(layerBounds)) continue
            val wasVisible = layer.isVisible
            layer.isVisible = true
            patchCanvas.save()
            patchCanvas.translate(-rect.left.toFloat(), -rect.top.toFloat())
            layer.draw(patchCanvas)
            patchCanvas.restore()
            layer.isVisible = wasVisible
            carriedOver.add(layer)
        }

        // Keep only the painted pixels of the fresh result (mask alpha + SRC_IN) and draw them
        // over the carried content, so re-inpainting an area always replaces the old pixels.
        val freshPixels = try {
            android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        } catch (e: OutOfMemoryError) {
            patch.recycle()
            if (inpainted !== regionSource && !regionSource.isRecycled) regionSource.recycle()
            if (!inpainted.isRecycled) inpainted.recycle()
            if (!maskBitmap.isRecycled) maskBitmap.recycle()
            return null
        }
        val freshCanvas = android.graphics.Canvas(freshPixels)
        freshCanvas.drawBitmap(maskBitmap, 0f, 0f, null)
        val srcInPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_IN)
        }
        freshCanvas.drawBitmap(inpainted, 0f, 0f, srcInPaint)
        patchCanvas.drawBitmap(freshPixels, 0f, 0f, null)
        freshPixels.recycle()

        if (inpainted !== regionSource && !regionSource.isRecycled) regionSource.recycle()
        if (!inpainted.isRecycled) inpainted.recycle()
        if (!maskBitmap.isRecycled) maskBitmap.recycle()

        // Skip regions that ended up empty instead of adding a transparent layer.
        var hasInk = false
        val row = IntArray(w)
        var scanY = 0
        while (scanY < h && !hasInk) {
            patch.getPixels(row, 0, w, 0, scanY, w, 1)
            for (pixel in row) {
                if ((pixel ushr 24) != 0) {
                    hasInk = true
                    break
                }
            }
            scanY++
        }
        if (!hasInk) {
            patch.recycle()
            return null
        }

        replacedLayers.addAll(carriedOver)

        return com.astral.typer.models.ImageLayer(patch, null).apply {
            x = rect.exactCenterX()
            y = rect.exactCenterY()
            rotation = 0f
            scaleX = 1f
            scaleY = 1f
            isVisible = true
            isLocked = true
            name = "Inpaint Mask"
            groupId = com.astral.typer.models.Layer.INPAINT_GROUP_ID
            groupName = com.astral.typer.models.Layer.INPAINT_GROUP_NAME
            opacity = 255
            blendMode = "NORMAL"
            isOpacityGradient = false
            opacityStart = 255
            opacityEnd = 0
            opacityAngle = 0
        }
    }

    private fun setupBottomMenu() {
        // Insert Actions
        binding.btnInsertText.setOnClickListener {
            canvasView.addTextLayer("Double Tap to Edit")
        }

        binding.btnInsertImage.setOnClickListener {
            addImageLauncher.launch("image/*")
        }

        binding.btnInsertShape.setOnClickListener {
            showShapePicker()
        }

        binding.btnInsertBrush.setOnClickListener {
            canvasView.addBrushLayer()
        }

        // Top Bar Add Button
        binding.btnAdd.setOnClickListener { view ->
            val popup = androidx.appcompat.widget.PopupMenu(this, view)
            popup.menu.add("Text")
            popup.menu.add("Image")
            popup.menu.add("Shape")
            popup.menu.add("Brush")
            popup.setOnMenuItemClickListener {
                 if (it.title == "Text") canvasView.addTextLayer("Double Tap to Edit")
                 else if (it.title == "Image") addImageLauncher.launch("image/*")
                 else if (it.title == "Shape") showShapePicker()
                 else if (it.title == "Brush") canvasView.addBrushLayer()
                 true
            }
            popup.show()
        }

        // Property Actions
        binding.btnTopTyper.setOnClickListener { toggleTyperMode() }
        binding.btnPropQuickEdit.setOnClickListener { toggleMenu("QUICK_EDIT") { showQuickEditMenu() } }
        binding.btnPropFont.setOnClickListener { toggleMenu("FONT") { showFontPicker() } }
        binding.btnPropColor.setOnClickListener { toggleMenu("COLOR") { showColorPicker() } }
        binding.btnPropBrush.setOnClickListener { toggleMenu("BRUSH") { showBrushMenu() } }
        binding.btnPropFormat.setOnClickListener { toggleMenu("FORMAT") { showFormatMenu() } }
        binding.btnPropEffect.setOnClickListener { toggleMenu("EFFECT") { showEffectMenu() } }

        // New Spacing Menu
        binding.btnPropSpacing.setOnClickListener { toggleMenu("SPACING") { showSpacingMenu() } }

        binding.btnPropStroke.setOnClickListener { toggleMenu("STROKE") { showStrokeMenu() } }
        binding.btnPropDoubleStroke.setOnClickListener { toggleMenu("DOUBLE_STROKE") { showDoubleStrokeMenu() } }
        binding.btnPropShadow.setOnClickListener { toggleMenu("SHADOW") { showShadowControls() } }
        binding.btnPropGradation.setOnClickListener { toggleMenu("GRADATION") { showGradationControls() } }
        binding.btnPropTexture.setOnClickListener { toggleMenu("TEXTURE") { showTextureMenu() } }
        binding.btnPropErase.setOnClickListener { toggleMenu("ERASE") { showEraseMenu() } }

        binding.btnPropWarp.setOnClickListener {
            if (currentMenuType == "WARP") {
                toggleWarpMode(false)
                hidePropertyDetail()
            } else {
                toggleMenu("WARP") {
                    showWarpMenu()
                }
            }
        }

        binding.btnPropPuppetWarp.setOnClickListener {
            if (currentMenuType == "PUPPET_WARP") {
                togglePuppetWarpMode(false)
                hidePropertyDetail()
            } else {
                toggleMenu("PUPPET_WARP") {
                    showPuppetWarpMenu()
                }
            }
        }

        binding.btnPropOpacity.setOnClickListener { toggleMenu("OPACITY") { showOpacityMenu() } }

        binding.btnPropPerspective.setOnClickListener {
            if (currentMenuType == "PERSPECTIVE") {
                // Toggle Off (Exit Mode)
                togglePerspectiveMode(false)
                hidePropertyDetail()
            } else {
                toggleMenu("PERSPECTIVE") {
                    showPerspectiveMenu()
                }
            }
        }

        // Top Bar
        binding.btnBack.setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        binding.btnSave.setOnClickListener { showSaveSidebar() }

        binding.btnCut.setOnClickListener {
            if (canvasView.isCutModeActive() || btnApplyCut != null) {
                exitCutModeUI()
            } else {
                enterCutMode()
            }
        }

        binding.btnEraser.setOnClickListener {
            toggleInpaintMode()
        }

        // Undo/Redo/Layers
        binding.btnUndo.setOnClickListener {
            if (isInpaintMode) {
                 // Mask Undo First
                 if (!canvasView.undoInpaintMask()) {
                     // If no mask to undo, undo Inpaint Result (Bitmap or Layer)
                     val currentBg = canvasView.getBackgroundImage()
                     val restoredBg = com.astral.typer.utils.UndoManager.undoBitmap(currentBg)
                     if (restoredBg != null) {
                         canvasView.setBackgroundImage(restoredBg)
                         canvasView.restorePreviousInpaintMask()
                         Toast.makeText(this, "Undid Inpaint", Toast.LENGTH_SHORT).show()
                     } else {
                         val restoredLayers = com.astral.typer.utils.UndoManager.undo(canvasView.getLayers())
                         if (restoredLayers != null) {
                             canvasView.setLayers(restoredLayers)
                             canvasView.restorePreviousInpaintMask()
                             Toast.makeText(this, "Undid Inpaint", Toast.LENGTH_SHORT).show()
                         } else {
                             Toast.makeText(this, "Nothing to Undo", Toast.LENGTH_SHORT).show()
                         }
                     }
                 }
            } else if (currentMenuType == "ERASE") {
                // Layer Erase Undo
                canvasView.undoLayerErase()
                Toast.makeText(this, "Undid Erasure", Toast.LENGTH_SHORT).show()
            } else {
                val restored = com.astral.typer.utils.UndoManager.undo(canvasView.getLayers())
                if (restored != null) {
                    canvasView.setLayers(restored)
                } else {
                    Toast.makeText(this, "Nothing to Undo", Toast.LENGTH_SHORT).show()
                }
            }
        }

        binding.btnRedo.setOnClickListener {
            if (isInpaintMode) {
                // Mask Redo First
                if (!canvasView.redoInpaintMask()) {
                    // Try to redo Bitmap or Layer
                    val currentBg = canvasView.getBackgroundImage()
                    val restoredBg = com.astral.typer.utils.UndoManager.redoBitmap(currentBg)
                    if (restoredBg != null) {
                         canvasView.setBackgroundImage(restoredBg)
                         Toast.makeText(this, "Redid Inpaint", Toast.LENGTH_SHORT).show()
                    } else {
                        val restoredLayers = com.astral.typer.utils.UndoManager.redo(canvasView.getLayers())
                        if (restoredLayers != null) {
                            canvasView.setLayers(restoredLayers)
                            Toast.makeText(this, "Redid Inpaint", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(this, "Nothing to Redo", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            } else {
                val restored = com.astral.typer.utils.UndoManager.redo(canvasView.getLayers())
                if (restored != null) {
                    canvasView.setLayers(restored)
                } else {
                    Toast.makeText(this, "Nothing to Redo", Toast.LENGTH_SHORT).show()
                }
            }
        }

        binding.btnLayers.setOnClickListener { showLayerMenu() }

        // Property Actions
        binding.btnPropStyle.setOnClickListener { toggleMenu("STYLE") { showStyleMenu() } }

        // Apply the user's preferred order for the text-layer property menus.
        com.astral.typer.utils.BottomMenuOrder.applyOrder(
            binding.menuPropertiesContainer,
            getSharedPreferences(com.astral.typer.utils.BottomMenuOrder.PREFS_NAME, MODE_PRIVATE)
        )
    }

    private fun saveCurrentStyle(layer: TextLayer) {
        val dialogView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpToPx(20), dpToPx(16), dpToPx(20), dpToPx(16))
        }

        val nameInput = EditText(this).apply {
            hint = "Style Name"
            setText(layer.name)
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            setHintTextColor(Color.GRAY)
        }
        dialogView.addView(nameInput)

        val folders = StyleManager.getFolders()
        val folderNames = mutableListOf("None (Unassigned)")
        folderNames.addAll(folders.map { it.name })

        val spinner = android.widget.Spinner(this).apply {
            val adapter = android.widget.ArrayAdapter(
                this@EditorActivity,
                android.R.layout.simple_spinner_dropdown_item,
                folderNames
            )
            setAdapter(adapter)
            // Preselect currently filtered folder if a specific folder is active
            if (selectedStyleFolderId != "ALL" && selectedStyleFolderId != "UNASSIGNED") {
                val folderIndex = folders.indexOfFirst { it.id == selectedStyleFolderId }
                if (folderIndex != -1) {
                    setSelection(folderIndex + 1)
                }
            }
        }

        val spinnerLabel = TextView(this).apply {
            text = "Select Folder:"
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary))
            setPadding(0, dpToPx(12), 0, dpToPx(4))
        }
        dialogView.addView(spinnerLabel)
        dialogView.addView(spinner)

        android.app.AlertDialog.Builder(this)
            .setTitle("Save Current Style")
            .setView(dialogView)
            .setPositiveButton("Save") { _, _ ->
                val customName = nameInput.text.toString().trim()
                val selectedPos = spinner.selectedItemPosition
                val folderId = if (selectedPos > 0 && selectedPos - 1 < folders.size) {
                    folders[selectedPos - 1].id
                } else null

                StyleManager.saveStyle(this, layer, folderId = folderId, customName = customName)
                Toast.makeText(this, "Style Saved", Toast.LENGTH_SHORT).show()
                showStyleMenu()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showEffectMenu() {
        val container = prepareContainer()
        val layer = canvasView.getSelectedLayer() ?: return
        val stylableLayer = layer as? StylableLayer ?: return

        val getEffect = { stylableLayer.currentEffect }
        val getSecondaryEffect = { stylableLayer.secondaryEffect }
        val getTertiaryEffect = { stylableLayer.tertiaryEffect }
        val setEffect = { e: TextEffectType -> stylableLayer.currentEffect = e }
        val setSecondaryEffect = { e: TextEffectType -> stylableLayer.secondaryEffect = e }
        val setTertiaryEffect = { e: TextEffectType -> stylableLayer.tertiaryEffect = e }

        // Wrap everything in a ScrollView to ensure sliders are visible on small screens/landscape
        val mainScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val mainLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        mainScroll.addView(mainLayout)
        container.addView(mainScroll)

        val cardsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val cardsLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(16, 16, 16, 16)
        }

        // Helper to create Effect Cards
        fun createCard(title: String, effectType: TextEffectType, isSelected: Boolean, isSecondary: Boolean, isTertiary: Boolean, onClick: () -> Unit, onDoubleClick: () -> Unit): View {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dpToPx(120), dpToPx(140)).apply {
                    setMargins(8, 8, 8, 8)
                }

                val defaultBorderColor = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appCardBorderColor)
                val defaultBorderWidth = com.astral.typer.utils.ThemeUtils.getDimensionFromAttr(this@EditorActivity, com.astral.typer.R.attr.appCardBorderWidth).toInt()

                val borderColor = if (isSelected) Color.CYAN else if (isSecondary) Color.MAGENTA else if (isTertiary) Color.YELLOW else defaultBorderColor
                val borderWidth = if (isSelected || isSecondary || isTertiary) dpToPx(2) else defaultBorderWidth

                val bgColor = if (isSelected || isSecondary || isTertiary) com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor) else com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appInputBgColor)

                background = GradientDrawable().apply {
                    setColor(bgColor)
                    cornerRadius = dpToPx(8).toFloat()
                    setStroke(borderWidth, borderColor)
                }

                val gestureDetector = android.view.GestureDetector(context, object : android.view.GestureDetector.SimpleOnGestureListener() {
                    override fun onSingleTapConfirmed(e: android.view.MotionEvent): Boolean {
                        onClick()
                        return true
                    }
                    override fun onDoubleTap(e: android.view.MotionEvent): Boolean {
                        onDoubleClick()
                        return true
                    }
                })

                setOnTouchListener { _, event ->
                    gestureDetector.onTouchEvent(event)
                    true
                }
            }

            // Generate Preview
            val previewBitmap = android.graphics.Bitmap.createBitmap(dpToPx(100), dpToPx(60), android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(previewBitmap)
            val dummyLayer = if (layer is ShapeLayer) {
                ShapeLayer(layer.shapeName).apply {
                    color = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary); currentEffect = effectType
                    if (effectType == TextEffectType.LONG_SHADOW) shadowColor = Color.DKGRAY
                    if (effectType == TextEffectType.NOISE) {
                        val lum = Color.red(color) + Color.green(color) + Color.blue(color)
                        noiseColor = if (lum > 380) Color.BLACK else Color.WHITE
                        noiseFrequency = 0.08f
                    }
                }
            } else {
                TextLayer("Abc").apply {
                    fontSize = dpToPx(30).toFloat(); color = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary); currentEffect = effectType
                    if (effectType == TextEffectType.LONG_SHADOW) shadowColor = Color.DKGRAY
                    if (effectType == TextEffectType.NOISE) {
                        val lum = Color.red(color) + Color.green(color) + Color.blue(color)
                        noiseColor = if (lum > 380) Color.BLACK else Color.WHITE
                        noiseFrequency = 0.08f
                    }
                }
            }
            // Center the dummy layer on the preview canvas
            dummyLayer.x = dpToPx(50).toFloat()
            dummyLayer.y = dpToPx(30).toFloat()
            dummyLayer.draw(canvas)

            val imgPreview = android.widget.ImageView(this).apply {
                setImageBitmap(previewBitmap)
                layoutParams = LinearLayout.LayoutParams(dpToPx(100), dpToPx(60)).apply {
                    setMargins(0, 16, 0, 0)
                }
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            }
            card.addView(imgPreview)

            val tv = TextView(this).apply {
                text = title
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(8, 8, 8, 8)
            }
            card.addView(tv)
            return card
        }

        // Tapping a card of an already active effect deactivates it. The remaining effects
        // shift up one slot (third -> second, second -> first) so the chain never has holes.
        val handleEffectToggle = toggle@ { effect: TextEffectType, isToggleOff: Boolean ->
            if (effect == TextEffectType.NONE) {
                setEffect(TextEffectType.NONE)
                setSecondaryEffect(TextEffectType.NONE)
                setTertiaryEffect(TextEffectType.NONE)
            } else if (isToggleOff || getEffect() == effect || getSecondaryEffect() == effect || getTertiaryEffect() == effect) {
                when (effect) {
                    getEffect() -> {
                        setEffect(getSecondaryEffect())
                        setSecondaryEffect(getTertiaryEffect())
                        setTertiaryEffect(TextEffectType.NONE)
                    }
                    getSecondaryEffect() -> {
                        setSecondaryEffect(getTertiaryEffect())
                        setTertiaryEffect(TextEffectType.NONE)
                    }
                    getTertiaryEffect() -> {
                        setTertiaryEffect(TextEffectType.NONE)
                    }
                    else -> {
                        // Effect is not in any slot; nothing to deactivate.
                    }
                }
                canvasView.invalidate()
                showEffectMenu()
                return@toggle
            } else {
                if (getEffect() == TextEffectType.NONE) {
                    setEffect(effect)
                } else if (getSecondaryEffect() == TextEffectType.NONE && getEffect() != effect) {
                    setSecondaryEffect(effect)
                } else if (getTertiaryEffect() == TextEffectType.NONE && getEffect() != effect && getSecondaryEffect() != effect) {
                    setTertiaryEffect(effect)
                } else if (getEffect() != effect && getSecondaryEffect() != effect && getTertiaryEffect() != effect) {
                    setEffect(getSecondaryEffect())
                    setSecondaryEffect(getTertiaryEffect())
                    setTertiaryEffect(effect)
                }
            }

            // Defaults
            if (effect == TextEffectType.CHROMATIC_ABERRATION && stylableLayer.chromaticShift == 0f) stylableLayer.chromaticShift = 5f
            if (effect == TextEffectType.CHROMATIC_ABERRATION_2) {
                if (stylableLayer.chromaticShift == 0f || stylableLayer.chromaticShift == 5f) stylableLayer.chromaticShift = 7f
                if (stylableLayer.chromaticBlur == 0f) stylableLayer.chromaticBlur = 8f
                if (stylableLayer.chromaticColors.contentEquals(intArrayOf(0xFF00FFFF.toInt(), 0xFFFFFF00.toInt(), 0xFFFF00FF.toInt()))) {
                    stylableLayer.chromaticColors = intArrayOf(0xFF0040FF.toInt(), 0xFFFF1A00.toInt(), 0xFF00FF40.toInt())
                }
            }
            if (effect == TextEffectType.GLITCH) {
                if (stylableLayer.glitchIntensity == 0f) stylableLayer.glitchIntensity = 1.0f
            }
            if (effect == TextEffectType.GLITCH2) {
                if (stylableLayer.glitchAmount == 0f) stylableLayer.glitchAmount = 20f
                if (stylableLayer.glitchDistance == 0f) stylableLayer.glitchDistance = 15f
            }
            if (effect == TextEffectType.PIXELATION && stylableLayer.pixelBlockSize == 0f) stylableLayer.pixelBlockSize = 10f
            if (effect == TextEffectType.NEON && stylableLayer.neonRadius == 0f) stylableLayer.neonRadius = 30f
            if (effect == TextEffectType.LONG_SHADOW && stylableLayer.longShadowLength == 0f) stylableLayer.longShadowLength = 30f
            if (effect == TextEffectType.GAUSSIAN_BLUR && stylableLayer.blurRadius == 0f) stylableLayer.blurRadius = 10f
            if (effect == TextEffectType.HALFTONE && stylableLayer.halftoneDotSize == 0f) stylableLayer.halftoneDotSize = 10f
            if (effect == TextEffectType.TEXT_DECAY) {
                if (stylableLayer.decayIntensity == 0f) stylableLayer.decayIntensity = 0.5f
                if (stylableLayer.decayFadingLevel == 0f) stylableLayer.decayFadingLevel = 0.5f
            }
            if (effect == TextEffectType.WOOD_SCRATCH) {
                if (stylableLayer.woodScratchIntensity == 0f) stylableLayer.woodScratchIntensity = 0.5f
            }
            if (effect == TextEffectType.MOTION_BLUR) {
                if (stylableLayer.motionBlurKernelSize == 0) stylableLayer.motionBlurKernelSize = 5
                if (stylableLayer.motionBlurVelocityX == 0f && stylableLayer.motionBlurVelocityY == 0f) {
                    stylableLayer.motionBlurVelocityX = 20f
                    stylableLayer.motionBlurVelocityY = 0f
                }
            }
            if (effect == TextEffectType.TWIST) {
                if (stylableLayer.twistAngle == 0f) stylableLayer.twistAngle = 4.0f
                if (stylableLayer.twistRadius == 0f) stylableLayer.twistRadius = 200.0f
            }
            if (effect == TextEffectType.BULGE_PINCH) {
                if (stylableLayer.bulgeRadius == 0f) stylableLayer.bulgeRadius = 100.0f
                if (stylableLayer.bulgeStrength == 0f) stylableLayer.bulgeStrength = 1.0f
            }
            if (effect == TextEffectType.REFLECTION) {
                if (stylableLayer.reflectionBoundary == 0f) stylableLayer.reflectionBoundary = 0.5f
                if (stylableLayer.reflectionAmplitudeEnd == 0f) {
                    stylableLayer.reflectionAlphaStart = 1.0f
                    stylableLayer.reflectionAlphaEnd = 1.0f
                    stylableLayer.reflectionAmplitudeStart = 0.0f
                    stylableLayer.reflectionAmplitudeEnd = 20.0f
                    stylableLayer.reflectionWavelengthStart = 30.0f
                    stylableLayer.reflectionWavelengthEnd = 100.0f
                }
            }
            if (effect == TextEffectType.ZOOM_BLUR) {
                if (stylableLayer.zoomBlurStrength == 0f) stylableLayer.zoomBlurStrength = 0.1f
            }
            if (effect == TextEffectType.BEVEL_EMBOSS && stylableLayer.bevelDepth == 0f) {
                stylableLayer.bevelDepth = 6f
                stylableLayer.bevelHighlightAlpha = 0.75f
                stylableLayer.bevelShadowAlpha = 0.65f
                stylableLayer.bevelSoftness = 3f
            }
            if (effect == TextEffectType.BLOCK_EXTRUDE_3D && stylableLayer.extrudeDepth == 0f) {
                stylableLayer.extrudeDepth = 18f
            }
            if (effect == TextEffectType.INK_BLEED && stylableLayer.inkBleedIntensity == 0f) {
                stylableLayer.inkBleedIntensity = 6f
                stylableLayer.inkBleedRoughness = 5f
            }
            if (effect == TextEffectType.NOISE) {
                if (stylableLayer.noiseFrequency <= 0f) stylableLayer.noiseFrequency = 0.05f
                if (stylableLayer.noiseOpacity <= 0f) stylableLayer.noiseOpacity = 1.0f
            }

            canvasView.invalidate()
            showEffectMenu()
        }

        fun addEffectCard(title: String, effect: TextEffectType) {
            val isPrimary = getEffect() == effect
            val isSecondary = getSecondaryEffect() == effect
            val isTertiary = getTertiaryEffect() == effect
            cardsLayout.addView(createCard(title, effect, isPrimary, isSecondary, isTertiary,
                onClick = { handleEffectToggle(effect, false) },
                onDoubleClick = { handleEffectToggle(effect, true) }
            ))
        }

        val noEffectActive = getEffect() == TextEffectType.NONE && getSecondaryEffect() == TextEffectType.NONE && getTertiaryEffect() == TextEffectType.NONE
        cardsLayout.addView(createCard("None", TextEffectType.NONE, noEffectActive, false, false,
            onClick = { handleEffectToggle(TextEffectType.NONE, false) },
            onDoubleClick = { }
        ))

        addEffectCard("Chromatic", TextEffectType.CHROMATIC_ABERRATION)
        addEffectCard("Glitch 1", TextEffectType.GLITCH)
        addEffectCard("Glitch 2", TextEffectType.GLITCH2)
        addEffectCard("Pixelation", TextEffectType.PIXELATION)
        addEffectCard("Glow", TextEffectType.NEON)
        addEffectCard("Long Shadow", TextEffectType.LONG_SHADOW)
        addEffectCard("Bevel & Emboss", TextEffectType.BEVEL_EMBOSS)
        addEffectCard("3D Extrude", TextEffectType.BLOCK_EXTRUDE_3D)
        addEffectCard("Ink Bleed", TextEffectType.INK_BLEED)
        addEffectCard("Fiery", TextEffectType.FIERY)
        addEffectCard("Wavy", TextEffectType.WAVY)
        addEffectCard("Gaussian Blur", TextEffectType.GAUSSIAN_BLUR)
        addEffectCard("Radial Blur", TextEffectType.RADIAL_BLUR)
        addEffectCard("Motion Blur", TextEffectType.MOTION_BLUR)
        addEffectCard("Halftone", TextEffectType.HALFTONE)
        addEffectCard("Multi Gradient", TextEffectType.MULTI_GRADIENT)
        addEffectCard("Text Decay", TextEffectType.TEXT_DECAY)
        addEffectCard("Twist", TextEffectType.TWIST)
        addEffectCard("Bulge & Pinch", TextEffectType.BULGE_PINCH)
        addEffectCard("Reflection", TextEffectType.REFLECTION)
        addEffectCard("Zoom Blur", TextEffectType.ZOOM_BLUR)
        addEffectCard("Speed Line", TextEffectType.SPEED_LINE)
        addEffectCard("Wood Scratch", TextEffectType.WOOD_SCRATCH)
        addEffectCard("Noise", TextEffectType.NOISE)
        addEffectCard("Text Tail", TextEffectType.TEXT_TAIL)

        cardsScroll.addView(cardsLayout)
        mainLayout.addView(cardsScroll)

        if (getEffect() != TextEffectType.NONE) {
            val primaryEffect = getEffect()
            cardsScroll.post {
                for (i in 0 until cardsLayout.childCount) {
                    val card = cardsLayout.getChildAt(i)
                    if (card.tag == primaryEffect) {
                        cardsScroll.smoothScrollTo(card.left, 0)
                        break
                    }
                }
            }
        }

        // Settings Container for specific effects
        val settingsLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 8, 16, 8)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        // Helper to check if effect is active
        val isEffectActive = { effect: TextEffectType -> getEffect() == effect || getSecondaryEffect() == effect || getTertiaryEffect() == effect }

        if (isEffectActive(TextEffectType.LONG_SHADOW)) {
                val currentLen = stylableLayer.longShadowLength
                val s1 = createSlider("Length: ${currentLen.toInt()}", currentLen.toInt(), 100) {
                    stylableLayer.longShadowLength = it.toFloat()
                    canvasView.invalidate()
                }
                val tv1 = s1.findViewWithTag<TextView>("SLIDER_LABEL")
                s1.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.longShadowLength = p.toFloat()
                        tv1?.text = "Length: $p"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s1)

                val currentAngle = stylableLayer.longShadowAngle
                val s2 = createSlider("Angle: ${currentAngle.toInt()}°", currentAngle.toInt(), 360) {
                    stylableLayer.longShadowAngle = it.toFloat()
                    canvasView.invalidate()
                }
                val tv2 = s2.findViewWithTag<TextView>("SLIDER_LABEL")
                s2.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.longShadowAngle = p.toFloat()
                        tv2?.text = "Angle: $p°"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s2)
                val tvColor = TextView(this).apply { text = "Shadow Color"; setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary)); setPadding(0,16,0,0) }
                settingsLayout.addView(tvColor)
                settingsLayout.addView(createColorScroll(stylableLayer.longShadowColor,
                    { c -> stylableLayer.longShadowColor = c; canvasView.invalidate(); showEffectMenu() },
                    { showColorWheelDialogForProperty(stylableLayer.longShadowColor) { c -> stylableLayer.longShadowColor = c; canvasView.invalidate(); showEffectMenu() } }
                ))
        }
        if (isEffectActive(TextEffectType.FIERY)) {
                val currentFieryInt = stylableLayer.fieryIntensity
                val s1 = createSlider("Intensity: ${(currentFieryInt * 100).toInt()}%", (currentFieryInt * 100).toInt(), 100) {
                    stylableLayer.fieryIntensity = it / 100f
                    canvasView.invalidate()
                }
                val tv1 = s1.findViewWithTag<TextView>("SLIDER_LABEL")
                s1.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.fieryIntensity = p / 100f
                        tv1?.text = "Intensity: $p%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s1)
                val tvColor = TextView(this).apply { text = "Fire Color"; setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary)); setPadding(0,16,0,0) }
                settingsLayout.addView(tvColor)
                settingsLayout.addView(createColorScroll(stylableLayer.fieryColor,
                    { c -> stylableLayer.fieryColor = c; canvasView.invalidate(); showEffectMenu() },
                    { showColorWheelDialogForProperty(stylableLayer.fieryColor) { c -> stylableLayer.fieryColor = c; canvasView.invalidate(); showEffectMenu() } }
                ))
        }
        if (isEffectActive(TextEffectType.WAVY)) {
                val currentWInt = stylableLayer.wavyIntensity
                val s1 = createSlider("Intensity: ${(currentWInt * 100).toInt()}%", (currentWInt * 100).toInt(), 100) {
                    stylableLayer.wavyIntensity = it / 100f
                    canvasView.invalidate()
                }
                val tv1 = s1.findViewWithTag<TextView>("SLIDER_LABEL")
                s1.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.wavyIntensity = p / 100f
                        tv1?.text = "Intensity: $p%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s1)

                val currentFreq = stylableLayer.wavyFrequency
                val s2 = createSlider("Frequency: ${currentFreq.toInt()}", currentFreq.toInt(), 50) {
                    stylableLayer.wavyFrequency = it.toFloat()
                    canvasView.invalidate()
                }
                val tv2 = s2.findViewWithTag<TextView>("SLIDER_LABEL")
                s2.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.wavyFrequency = p.toFloat()
                        tv2?.text = "Frequency: $p"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s2)
        }
        if (isEffectActive(TextEffectType.RADIAL_BLUR)) {
                val currentInner = stylableLayer.radialBlurInnerRadius
                val s1 = createSlider("Clear Area: ${currentInner.toInt()}", currentInner.toInt(), 500) {
                    stylableLayer.radialBlurInnerRadius = it.toFloat()
                    canvasView.invalidate()
                }
                val tv1 = s1.findViewWithTag<TextView>("SLIDER_LABEL")
                s1.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.radialBlurInnerRadius = p.toFloat()
                        tv1?.text = "Clear Area: $p"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s1)

                val currentMotion = stylableLayer.radialBlurMotionStrength
                val s2 = createSlider("Motion Strength: ${currentMotion.toInt()}", currentMotion.toInt(), 180) {
                    stylableLayer.radialBlurMotionStrength = it.toFloat()
                    canvasView.invalidate()
                }
                val tv2 = s2.findViewWithTag<TextView>("SLIDER_LABEL")
                s2.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.radialBlurMotionStrength = p.toFloat()
                        tv2?.text = "Motion Strength: $p"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s2)

                val currentCX = stylableLayer.radialBlurCenterX
                val s3 = createSlider("Center X: ${(currentCX * 100).toInt()}%", (currentCX * 100).toInt(), 100) {
                    stylableLayer.radialBlurCenterX = it / 100f
                    canvasView.invalidate()
                }
                val tv3 = s3.findViewWithTag<TextView>("SLIDER_LABEL")
                s3.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.radialBlurCenterX = p / 100f
                        tv3?.text = "Center X: $p%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s3)

                val currentCY = stylableLayer.radialBlurCenterY
                val s4 = createSlider("Center Y: ${(currentCY * 100).toInt()}%", (currentCY * 100).toInt(), 100) {
                    stylableLayer.radialBlurCenterY = it / 100f
                    canvasView.invalidate()
                }
                val tv4 = s4.findViewWithTag<TextView>("SLIDER_LABEL")
                s4.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.radialBlurCenterY = p / 100f
                        tv4?.text = "Center Y: $p%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s4)
        }
        if (isEffectActive(TextEffectType.MOTION_BLUR)) {
                // Shader Selection (Shader 1 vs Shader 2)
                val shaderRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    setPadding(0, 8, 0, 8)
                }

                val shaderLabel = TextView(this).apply {
                    text = "Shader:"
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                    textSize = 12f
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { setMargins(0, 0, 16, 0) }
                }
                shaderRow.addView(shaderLabel)

                var btnShader1Ref: android.widget.Button? = null
                var btnShader2Ref: android.widget.Button? = null

                fun updateShaderButtons() {
                    val isV1 = stylableLayer.motionBlurShaderVersion == 1
                    btnShader1Ref?.apply {
                        setTextColor(if (isV1) Color.CYAN else Color.WHITE)
                        background = GradientDrawable().apply {
                            setColor(if (isV1) Color.parseColor("#3300FFFF") else Color.parseColor("#333333"))
                            cornerRadius = dpToPx(8).toFloat()
                            if (isV1) setStroke(dpToPx(1), Color.CYAN)
                        }
                    }
                    btnShader2Ref?.apply {
                        setTextColor(if (!isV1) Color.CYAN else Color.WHITE)
                        background = GradientDrawable().apply {
                            setColor(if (!isV1) Color.parseColor("#3300FFFF") else Color.parseColor("#333333"))
                            cornerRadius = dpToPx(8).toFloat()
                            if (!isV1) setStroke(dpToPx(1), Color.CYAN)
                        }
                    }
                }

                val btnShader1 = android.widget.Button(this).apply {
                    text = "Shader 1"
                    textSize = 11f
                    isAllCaps = false
                    layoutParams = LinearLayout.LayoutParams(dpToPx(90), dpToPx(36)).apply {
                        setMargins(0, 0, 8, 0)
                    }
                    setOnClickListener {
                        stylableLayer.motionBlurShaderVersion = 1
                        updateShaderButtons()
                        canvasView.invalidate()
                    }
                }
                btnShader1Ref = btnShader1
                shaderRow.addView(btnShader1)

                val btnShader2 = android.widget.Button(this).apply {
                    text = "Shader 2"
                    textSize = 11f
                    isAllCaps = false
                    layoutParams = LinearLayout.LayoutParams(dpToPx(90), dpToPx(36))
                    setOnClickListener {
                        stylableLayer.motionBlurShaderVersion = 2
                        updateShaderButtons()
                        canvasView.invalidate()
                    }
                }
                btnShader2Ref = btnShader2
                shaderRow.addView(btnShader2)

                updateShaderButtons()
                settingsLayout.addView(shaderRow)

                val currentKernel = stylableLayer.motionBlurKernelSize.coerceIn(5, 101)
                val initialKernel = if (currentKernel % 2 == 0) currentKernel + 1 else currentKernel
                val initialProgress = (initialKernel - 5) / 2

                val s1 = createSlider("Kernel Size: $initialKernel", initialProgress, 48) { p ->
                    val oddKernel = 5 + p * 2
                    stylableLayer.motionBlurKernelSize = oddKernel
                    canvasView.invalidate()
                }
                val tv1 = s1.findViewWithTag<TextView>("SLIDER_LABEL")
                s1.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        val oddKernel = 5 + p * 2
                        stylableLayer.motionBlurKernelSize = oddKernel
                        tv1?.text = "Kernel Size: $oddKernel"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s1)

                val currentOffset = stylableLayer.motionBlurOffset.coerceIn(-200f, 200f)
                val initialOffsetProgress = (currentOffset + 200f).toInt()
                val s2 = createSlider("Offset: ${currentOffset.toInt()}", initialOffsetProgress, 400) { p ->
                    stylableLayer.motionBlurOffset = (p - 200).toFloat()
                    canvasView.invalidate()
                }
                val tv2 = s2.findViewWithTag<TextView>("SLIDER_LABEL")
                s2.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        val offsetVal = (p - 200).toFloat()
                        stylableLayer.motionBlurOffset = offsetVal
                        tv2?.text = "Offset: ${offsetVal.toInt()}"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s2)

                val currentVX = stylableLayer.motionBlurVelocityX.coerceIn(-200f, 200f)
                val initialVXProgress = (currentVX + 200f).toInt()
                val s3 = createSlider("Velocity X: ${currentVX.toInt()}", initialVXProgress, 400) { p ->
                    stylableLayer.motionBlurVelocityX = (p - 200).toFloat()
                    canvasView.invalidate()
                }
                val tv3 = s3.findViewWithTag<TextView>("SLIDER_LABEL")
                s3.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        val vxVal = (p - 200).toFloat()
                        stylableLayer.motionBlurVelocityX = vxVal
                        tv3?.text = "Velocity X: ${vxVal.toInt()}"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s3)

                val currentVY = stylableLayer.motionBlurVelocityY.coerceIn(-200f, 200f)
                val initialVYProgress = (currentVY + 200f).toInt()
                val s4 = createSlider("Velocity Y: ${currentVY.toInt()}", initialVYProgress, 400) { p ->
                    stylableLayer.motionBlurVelocityY = (p - 200).toFloat()
                    canvasView.invalidate()
                }
                val tv4 = s4.findViewWithTag<TextView>("SLIDER_LABEL")
                s4.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        val vyVal = (p - 200).toFloat()
                        stylableLayer.motionBlurVelocityY = vyVal
                        tv4?.text = "Velocity Y: ${vyVal.toInt()}"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s4)
        }
        if (isEffectActive(TextEffectType.GAUSSIAN_BLUR)) {
                val currentBlur = stylableLayer.blurRadius
                val s1 = createSlider("Blur Strength: ${currentBlur.toInt()}", currentBlur.toInt(), 50) {
                    stylableLayer.blurRadius = it.toFloat()
                    canvasView.invalidate()
                }
                val tv1 = s1.findViewWithTag<TextView>("SLIDER_LABEL")
                s1.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.blurRadius = p.toFloat()
                        tv1?.text = "Blur Strength: $p"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                s1.visibility = if (stylableLayer.isGradientBlur) View.GONE else View.VISIBLE
                settingsLayout.addView(s1)

                val gradientBlurContainer = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    visibility = if (stylableLayer.isGradientBlur) View.VISIBLE else View.GONE
                }

                val chkGradientBlur = android.widget.CheckBox(this).apply {
                    text = "Gradient Blur"
                    isChecked = stylableLayer.isGradientBlur
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                    buttonTintList = android.content.res.ColorStateList.valueOf(Color.CYAN)
                    setOnCheckedChangeListener { _, isChecked ->
                        stylableLayer.isGradientBlur = isChecked
                        s1.visibility = if (isChecked) View.GONE else View.VISIBLE
                        gradientBlurContainer.visibility = if (isChecked) View.VISIBLE else View.GONE
                        canvasView.invalidate()
                    }
                }
                settingsLayout.addView(chkGradientBlur)

                val currentLeft = stylableLayer.blurLeft
                val sLeft = createSlider("Left Blur: ${currentLeft.toInt()}", currentLeft.toInt(), 50) {
                    stylableLayer.blurLeft = it.toFloat()
                    canvasView.invalidate()
                }
                val tvLeft = sLeft.findViewWithTag<TextView>("SLIDER_LABEL")
                sLeft.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.blurLeft = p.toFloat()
                        tvLeft?.text = "Left Blur: $p"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                gradientBlurContainer.addView(sLeft)

                val currentRight = stylableLayer.blurRight
                val sRight = createSlider("Right Blur: ${currentRight.toInt()}", currentRight.toInt(), 50) {
                    stylableLayer.blurRight = it.toFloat()
                    canvasView.invalidate()
                }
                val tvRight = sRight.findViewWithTag<TextView>("SLIDER_LABEL")
                sRight.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.blurRight = p.toFloat()
                        tvRight?.text = "Right Blur: $p"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                gradientBlurContainer.addView(sRight)

                val currentAngle = stylableLayer.blurAngle
                val sAngle = createSlider("Angle: ${currentAngle.toInt()}°", currentAngle.toInt(), 360) {
                    stylableLayer.blurAngle = it.toFloat()
                    canvasView.invalidate()
                }
                val tvAngle = sAngle.findViewWithTag<TextView>("SLIDER_LABEL")
                sAngle.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.blurAngle = p.toFloat()
                        tvAngle?.text = "Angle: $p°"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                gradientBlurContainer.addView(sAngle)

                settingsLayout.addView(gradientBlurContainer)
        }
        if (isEffectActive(TextEffectType.HALFTONE)) {
                // 1. Type Spinner: INNER vs OUTER
                val tvTypeLabel = TextView(this).apply { text = "Halftone Type"; setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary)); setPadding(0,16,0,8) }
                settingsLayout.addView(tvTypeLabel)

                val spinnerType = android.widget.Spinner(this)
                val typeOptions = listOf("INNER", "OUTER")
                val typeAdapter = android.widget.ArrayAdapter(this, R.layout.item_spinner, typeOptions)
                typeAdapter.setDropDownViewResource(R.layout.item_spinner_dropdown)
                spinnerType.adapter = typeAdapter
                spinnerType.setSelection(typeOptions.indexOf(stylableLayer.halftoneType).coerceAtLeast(0))
                settingsLayout.addView(spinnerType)

                // 2. Shape Spinner: Dot, Square, Line
                val tvShapeLabel = TextView(this).apply { text = "Shape"; setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary)); setPadding(0,16,0,8) }
                settingsLayout.addView(tvShapeLabel)

                val spinnerShape = android.widget.Spinner(this)
                val shapeLabelOptions = listOf("Dot (lingkaran)", "Square (kotak)", "Line (garis)")
                val shapeValueOptions = listOf("DOT", "SQUARE", "LINE")
                val shapeAdapter = android.widget.ArrayAdapter(this, R.layout.item_spinner, shapeLabelOptions)
                shapeAdapter.setDropDownViewResource(R.layout.item_spinner_dropdown)
                spinnerShape.adapter = shapeAdapter
                spinnerShape.setSelection(shapeValueOptions.indexOf(stylableLayer.halftoneShape).coerceAtLeast(0))
                settingsLayout.addView(spinnerShape)

                // 3. Alpha Slider (0.0 to 1.0)
                val initialAlphaPercent = (stylableLayer.halftoneAlpha * 100f).toInt().coerceIn(0, 100)
                val sAlpha = createSlider("Alpha: $initialAlphaPercent%", initialAlphaPercent, 100) {
                    stylableLayer.halftoneAlpha = it / 100f
                    canvasView.invalidate()
                }
                val tvAlpha = sAlpha.findViewWithTag<TextView>("SLIDER_LABEL")
                sAlpha.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.halftoneAlpha = p / 100f
                        tvAlpha?.text = "Alpha: $p%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sAlpha)

                // 4. Density Slider (2.0 to 100.0)
                val initialDensity = stylableLayer.halftoneDensity.toInt().coerceIn(2, 100)
                val sDensity = createSlider("Density: $initialDensity", initialDensity, 100) {
                    stylableLayer.halftoneDensity = it.coerceAtLeast(2).toFloat()
                    canvasView.invalidate()
                }
                val tvDensity = sDensity.findViewWithTag<TextView>("SLIDER_LABEL")
                sDensity.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        val valCoerced = p.coerceAtLeast(2)
                        stylableLayer.halftoneDensity = valCoerced.toFloat()
                        tvDensity?.text = "Density: $valCoerced"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sDensity)

                // 5. Inner Continuous Checkbox (visible only if "INNER")
                val cbInnerContinuous = android.widget.CheckBox(this).apply {
                    text = "Continuous"
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                    isChecked = stylableLayer.isHalftoneInnerContinuous
                    setPadding(0, 12, 0, 4)
                }

                // 6. Range Slider (0 to 150, visible for OUTER or range-limited INNER)
                val initialRange = stylableLayer.halftoneRange.toInt().coerceIn(0, 150)
                val sRange = createSlider("Range: $initialRange", initialRange, 150) {
                    stylableLayer.halftoneRange = it.toFloat()
                    canvasView.invalidate()
                }
                val tvRange = sRange.findViewWithTag<TextView>("SLIDER_LABEL")
                sRange.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.halftoneRange = p.toFloat()
                        tvRange?.text = "Range: $p"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })

                // 7. Fading Intensity Slider (0.0 to 5.0, mapped as 0..50, visible for OUTER or range-limited INNER)
                val initialFadingVal = (stylableLayer.halftoneFadingIntensity * 10f).toInt().coerceIn(0, 50)
                val sFading = createSlider("Fading Intensity: ${initialFadingVal / 10f}", initialFadingVal, 50) {
                    stylableLayer.halftoneFadingIntensity = it / 10f
                    canvasView.invalidate()
                }
                val tvFading = sFading.findViewWithTag<TextView>("SLIDER_LABEL")
                sFading.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.halftoneFadingIntensity = p / 10f
                        tvFading?.text = "Fading Intensity: ${p / 10f}"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })

                // 8. Inner Halftone Offset X (DX) & Offset Y (DY) Sliders (-300 to +300, visible only if "INNER")
                val initialOffsetX = stylableLayer.halftoneOffsetX.toInt().coerceIn(-300, 300)
                val sOffsetX = createSlider("DX: $initialOffsetX", initialOffsetX + 300, 600) {
                    stylableLayer.halftoneOffsetX = (it - 300).toFloat()
                    canvasView.invalidate()
                }
                val tvOffsetX = sOffsetX.findViewWithTag<TextView>("SLIDER_LABEL")
                sOffsetX.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        val dxVal = p - 300
                        stylableLayer.halftoneOffsetX = dxVal.toFloat()
                        tvOffsetX?.text = "DX: $dxVal"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })

                val initialOffsetY = stylableLayer.halftoneOffsetY.toInt().coerceIn(-300, 300)
                val sOffsetY = createSlider("DY: $initialOffsetY", initialOffsetY + 300, 600) {
                    stylableLayer.halftoneOffsetY = (it - 300).toFloat()
                    canvasView.invalidate()
                }
                val tvOffsetY = sOffsetY.findViewWithTag<TextView>("SLIDER_LABEL")
                sOffsetY.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        val dyVal = p - 300
                        stylableLayer.halftoneOffsetY = dyVal.toFloat()
                        tvOffsetY?.text = "DY: $dyVal"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })

                fun updateSlidersVisibility(type: String) {
                    if (type == "OUTER") {
                        cbInnerContinuous.visibility = View.GONE
                        sRange.visibility = View.VISIBLE
                        sFading.visibility = View.VISIBLE
                        sOffsetX.visibility = View.GONE
                        sOffsetY.visibility = View.GONE
                    } else {
                        cbInnerContinuous.visibility = View.VISIBLE
                        val showRangeFade = !stylableLayer.isHalftoneInnerContinuous
                        sRange.visibility = if (showRangeFade) View.VISIBLE else View.GONE
                        sFading.visibility = if (showRangeFade) View.VISIBLE else View.GONE
                        sOffsetX.visibility = View.VISIBLE
                        sOffsetY.visibility = View.VISIBLE
                    }
                }

                cbInnerContinuous.setOnCheckedChangeListener { _, isChecked ->
                    stylableLayer.isHalftoneInnerContinuous = isChecked
                    updateSlidersVisibility(stylableLayer.halftoneType)
                    canvasView.invalidate()
                }

                updateSlidersVisibility(stylableLayer.halftoneType)
                settingsLayout.addView(cbInnerContinuous)
                settingsLayout.addView(sRange)
                settingsLayout.addView(sFading)
                settingsLayout.addView(sOffsetX)
                settingsLayout.addView(sOffsetY)

                spinnerType.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                        val selectedType = typeOptions[position]
                        stylableLayer.halftoneType = selectedType
                        updateSlidersVisibility(selectedType)
                        canvasView.invalidate()
                    }
                    override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
                }

                spinnerShape.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                        stylableLayer.halftoneShape = shapeValueOptions[position]
                        canvasView.invalidate()
                    }
                    override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
                }

                val tvColor = TextView(this).apply { text = "Halftone Color"; setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary)); setPadding(0,16,0,8) }
                settingsLayout.addView(tvColor)
                settingsLayout.addView(createColorScroll(stylableLayer.halftoneDotColor,
                    { c -> stylableLayer.halftoneDotColor = c; canvasView.invalidate(); showEffectMenu() },
                    { showColorWheelDialogForProperty(stylableLayer.halftoneDotColor) { c -> stylableLayer.halftoneDotColor = c; canvasView.invalidate(); showEffectMenu() } }
                ))

                val secondColorContainer = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    visibility = if (stylableLayer.isHalftoneSecondColor) View.VISIBLE else View.GONE
                }
                val tvSecondColor = TextView(this).apply {
                    text = "Second Color"
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                    setPadding(0, 8, 0, 8)
                }
                secondColorContainer.addView(tvSecondColor)
                secondColorContainer.addView(createColorScroll(stylableLayer.halftoneSecondColor,
                    { c -> stylableLayer.halftoneSecondColor = c; canvasView.invalidate(); showEffectMenu() },
                    { showColorWheelDialogForProperty(stylableLayer.halftoneSecondColor) { c -> stylableLayer.halftoneSecondColor = c; canvasView.invalidate(); showEffectMenu() } }
                ))

                val initialGradAngle = stylableLayer.halftoneGradientAngle.coerceIn(0, 360)
                val sHalftoneGradAngle = createSlider("Gradation Angle: ${initialGradAngle}°", initialGradAngle, 360) {
                    stylableLayer.halftoneGradientAngle = it
                    canvasView.invalidate()
                }
                val tvHalftoneGradAngle = sHalftoneGradAngle.findViewWithTag<TextView>("SLIDER_LABEL")
                sHalftoneGradAngle.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.halftoneGradientAngle = p
                        tvHalftoneGradAngle?.text = "Gradation Angle: ${p}°"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                secondColorContainer.addView(sHalftoneGradAngle)

                val cbSecondColor = android.widget.CheckBox(this).apply {
                    text = "Second Color (Gradient)"
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                    isChecked = stylableLayer.isHalftoneSecondColor
                    setPadding(0, 12, 0, 4)
                    setOnCheckedChangeListener { _, isChecked ->
                        stylableLayer.isHalftoneSecondColor = isChecked
                        secondColorContainer.visibility = if (isChecked) View.VISIBLE else View.GONE
                        canvasView.invalidate()
                    }
                }
                settingsLayout.addView(cbSecondColor)
                settingsLayout.addView(secondColorContainer)
        }
        if (isEffectActive(TextEffectType.MULTI_GRADIENT)) {
                // Multi Gradient Control
                val scrollPalette = HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                }

                val paletteContainer = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                }
                scrollPalette.addView(paletteContainer)

                data class PaletteItem(val name: String, val colors: IntArray)
                val palettes = listOf(
                    PaletteItem("Rainbow", intArrayOf(0xFFFF0000.toInt(), 0xFFFF7F00.toInt(), 0xFFFFFF00.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt(), 0xFF4B0082.toInt(), 0xFF9400D3.toInt())),
                    PaletteItem("Sunset", intArrayOf(0xFF2D3486.toInt(), 0xFFC53888.toInt(), 0xFFFA7D60.toInt(), 0xFFFFD363.toInt())),
                    PaletteItem("Cyberpunk", intArrayOf(0xFF00F0FF.toInt(), 0xFFFF0099.toInt(), 0xFFCCFF00.toInt())),
                    PaletteItem("Gold", intArrayOf(0xFFBF953F.toInt(), 0xFFFCF6BA.toInt(), 0xFFFFFFFF.toInt(), 0xFFFBF5B7.toInt(), 0xFFAA771C.toInt())),
                    PaletteItem("Cotton Candy", intArrayOf(0xFFA1C4FD.toInt(), 0xFFC2E9FB.toInt(), 0xFFFBC2EB.toInt(), 0xFFA6C1EE.toInt()))
                )

                for (p in palettes) {
                    val btn = android.widget.Button(this).apply {
                        text = p.name
                        setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                        textSize = 10f
                        background = GradientDrawable().apply {
                            orientation = GradientDrawable.Orientation.LEFT_RIGHT
                            colors = p.colors
                            cornerRadius = dpToPx(16).toFloat()
                            setStroke(dpToPx(1), Color.WHITE)
                        }
                        layoutParams = LinearLayout.LayoutParams(dpToPx(80), dpToPx(40)).apply {
                            setMargins(4,0,4,0)
                        }
                        setOnClickListener {
                            stylableLayer.multiGradientColors = p.colors
                            stylableLayer.multiGradientPositions = null
                            canvasView.invalidate()
                            showEffectMenu()
                        }
                    }
                    paletteContainer.addView(btn)
                }

                settingsLayout.addView(TextView(this).apply { text = "Select Palette"; setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary)) })
                settingsLayout.addView(scrollPalette)

                // Custom Color Controls (Start Color, Middle Color, End Color & Dominance Sliders)
                val currentColors = stylableLayer.multiGradientColors
                val currentPositions = stylableLayer.multiGradientPositions

                var customHasMid = true
                var customStartColor = Color.RED
                var customMidColor = Color.GREEN
                var customEndColor = Color.BLUE
                var customStartPos = 0.33f
                var customMidPos = 0.33f
                var customEndPos = 0.34f

                if (currentPositions != null && (currentPositions.size == 5 || currentPositions.size == 4) && currentColors.size == currentPositions.size) {
                    if (currentPositions.size == 5) {
                        customHasMid = true
                        customStartColor = currentColors[0]
                        customMidColor = currentColors[2]
                        customEndColor = currentColors[4]
                        customStartPos = currentPositions[1] * 2f
                        customMidPos = (currentPositions[2] - currentPositions[1] * 2f) * 2f
                        customEndPos = (1.0f - currentPositions[3]) * 2f
                    } else {
                        customHasMid = false
                        customStartColor = currentColors[0]
                        customEndColor = currentColors[3]
                        customStartPos = currentPositions[1] * 2f
                        customMidPos = 0.0f
                        customEndPos = (1.0f - currentPositions[2]) * 2f
                    }
                } else if (currentColors.isNotEmpty()) {
                    customStartColor = currentColors.first()
                    customEndColor = currentColors.last()
                    if (currentColors.size > 2) {
                        customHasMid = true
                        customMidColor = currentColors[currentColors.size / 2]
                    } else {
                        customHasMid = false
                    }
                }

                fun applyCustomMultiGradient(
                    hasMid: Boolean,
                    startCol: Int,
                    midCol: Int,
                    endCol: Int,
                    pStartRaw: Float,
                    pMidRaw: Float,
                    pEndRaw: Float
                ) {
                    val (pStart, pMid, pEnd) = com.astral.typer.utils.GradationHelper.getSafePortions(hasMid, pStartRaw, pMidRaw, pEndRaw)
                    val sStart = pStart / 2f
                    val sMid = pStart + pMid / 2f
                    val sEnd = 1.0f - pEnd / 2f
                    val sorted = if (hasMid) {
                        listOf(
                            startCol to 0.0f,
                            startCol to sStart,
                            midCol to sMid,
                            endCol to sEnd,
                            endCol to 1.0f
                        ).sortedBy { it.second }
                    } else {
                        listOf(
                            startCol to 0.0f,
                            startCol to sStart,
                            endCol to sEnd,
                            endCol to 1.0f
                        ).sortedBy { it.second }
                    }
                    stylableLayer.multiGradientColors = sorted.map { it.first }.toIntArray()
                    stylableLayer.multiGradientPositions = sorted.map { it.second.coerceIn(0f, 1f) }.toFloatArray()
                    canvasView.invalidate()
                }

                // Middle Color Toggle
                val middleColorToggleLayout = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, 16, 0, 16)
                }
                val chkMiddleColor = android.widget.CheckBox(this).apply {
                    setText("Middle Color")
                    isChecked = customHasMid
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                    buttonTintList = android.content.res.ColorStateList.valueOf(Color.CYAN)
                    setOnCheckedChangeListener { _, b ->
                        applyCustomMultiGradient(
                            b,
                            customStartColor,
                            customMidColor,
                            customEndColor,
                            customStartPos,
                            customMidPos,
                            customEndPos
                        )
                        showEffectMenu()
                    }
                }
                middleColorToggleLayout.addView(chkMiddleColor)
                settingsLayout.addView(middleColorToggleLayout)

                // Start Color
                settingsLayout.addView(TextView(this).apply {
                    text = "Start Color"
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary))
                })
                settingsLayout.addView(createColorScroll(customStartColor,
                    { c ->
                        applyCustomMultiGradient(
                            customHasMid,
                            c,
                            customMidColor,
                            customEndColor,
                            customStartPos,
                            customMidPos,
                            customEndPos
                        )
                        showEffectMenu()
                    },
                    {
                        showColorWheelDialogForProperty(customStartColor) { c ->
                            applyCustomMultiGradient(
                                customHasMid,
                                c,
                                customMidColor,
                                customEndColor,
                                customStartPos,
                                customMidPos,
                                customEndPos
                            )
                            showEffectMenu()
                        }
                    }
                ))

                val (pStart, pMid, pEnd) = com.astral.typer.utils.GradationHelper.getSafePortions(
                    customHasMid,
                    customStartPos,
                    customMidPos,
                    customEndPos
                )

                val initialStartProgress = (pStart * 100f).toInt().coerceIn(0, 100)
                val startPosSlider = createSlider("Start Dominance: $initialStartProgress%", initialStartProgress, 100) { }

                val initialMiddleProgress = (pMid * 100f).toInt().coerceIn(0, 100)
                val middlePosSlider = if (customHasMid) {
                    createSlider("Middle Dominance: $initialMiddleProgress%", initialMiddleProgress, 100) { }
                } else {
                    null
                }

                val initialEndProgress = (pEnd * 100f).toInt().coerceIn(0, 100)
                val endPosSlider = createSlider("End Dominance: $initialEndProgress%", initialEndProgress, 100) { }

                var isUpdatingSliders = false
                val applyPortionChange = { changedIndex: Int, progress: Int, fromUser: Boolean ->
                    if (fromUser && !isUpdatingSliders) {
                        isUpdatingSliders = true
                        val pNew = progress / 100f
                        var newStart = pStart
                        var newMid = pMid
                        var newEnd = pEnd

                        val (currStart, currMid, currEnd) = com.astral.typer.utils.GradationHelper.getSafePortions(
                            customHasMid,
                            customStartPos,
                            customMidPos,
                            customEndPos
                        )

                        if (customHasMid) {
                            val r = 1.0f - pNew
                            when (changedIndex) {
                                0 -> {
                                    newStart = pNew
                                    val otherSum = currMid + currEnd
                                    if (otherSum > 0.001f) {
                                        newMid = r * (currMid / otherSum)
                                        newEnd = r * (currEnd / otherSum)
                                    } else {
                                        newMid = r / 2f
                                        newEnd = r / 2f
                                    }
                                }
                                1 -> {
                                    newMid = pNew
                                    val otherSum = currStart + currEnd
                                    if (otherSum > 0.001f) {
                                        newStart = r * (currStart / otherSum)
                                        newEnd = r * (currEnd / otherSum)
                                    } else {
                                        newStart = r / 2f
                                        newEnd = r / 2f
                                    }
                                }
                                2 -> {
                                    newEnd = pNew
                                    val otherSum = currStart + currMid
                                    if (otherSum > 0.001f) {
                                        newStart = r * (currStart / otherSum)
                                        newMid = r * (currMid / otherSum)
                                    } else {
                                        newStart = r / 2f
                                        newMid = r / 2f
                                    }
                                }
                            }
                        } else {
                            val r = 1.0f - pNew
                            when (changedIndex) {
                                0 -> {
                                    newStart = pNew
                                    newEnd = r
                                }
                                2 -> {
                                    newEnd = pNew
                                    newStart = r
                                }
                            }
                        }

                        val sum = if (customHasMid) newStart + newMid + newEnd else newStart + newEnd
                        if (sum > 0f) {
                            newStart /= sum
                            if (customHasMid) newMid /= sum
                            newEnd /= sum
                        }

                        customStartPos = newStart
                        if (customHasMid) customMidPos = newMid
                        customEndPos = newEnd

                        applyCustomMultiGradient(
                            customHasMid,
                            customStartColor,
                            customMidColor,
                            customEndColor,
                            newStart,
                            newMid,
                            newEnd
                        )

                        val startProgress = (newStart * 100f).toInt().coerceIn(0, 100)
                        val midProgress = (newMid * 100f).toInt().coerceIn(0, 100)
                        val endProgress = (newEnd * 100f).toInt().coerceIn(0, 100)

                        startPosSlider.findViewWithTag<SeekBar>("SLIDER_BAR")?.progress = startProgress
                        startPosSlider.findViewWithTag<TextView>("SLIDER_LABEL")?.text = "Start Dominance: $startProgress%"

                        if (customHasMid) {
                            middlePosSlider?.findViewWithTag<SeekBar>("SLIDER_BAR")?.progress = midProgress
                            middlePosSlider?.findViewWithTag<TextView>("SLIDER_LABEL")?.text = "Middle Dominance: $midProgress%"
                        }

                        endPosSlider.findViewWithTag<SeekBar>("SLIDER_BAR")?.progress = endProgress
                        endPosSlider.findViewWithTag<TextView>("SLIDER_LABEL")?.text = "End Dominance: $endProgress%"

                        isUpdatingSliders = false
                    }
                }

                startPosSlider.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        applyPortionChange(0, p, b)
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(startPosSlider)

                if (customHasMid) {
                    settingsLayout.addView(TextView(this).apply {
                        text = "Middle Color"
                        setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary))
                        setPadding(0, 16, 0, 0)
                    })
                    settingsLayout.addView(createColorScroll(customMidColor,
                        { c ->
                            applyCustomMultiGradient(
                                customHasMid,
                                customStartColor,
                                c,
                                customEndColor,
                                customStartPos,
                                customMidPos,
                                customEndPos
                            )
                            showEffectMenu()
                        },
                        {
                            showColorWheelDialogForProperty(customMidColor) { c ->
                                applyCustomMultiGradient(
                                    customHasMid,
                                    customStartColor,
                                    c,
                                    customEndColor,
                                    customStartPos,
                                    customMidPos,
                                    customEndPos
                                )
                                showEffectMenu()
                            }
                        }
                    ))

                    middlePosSlider?.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                            applyPortionChange(1, p, b)
                        }
                        override fun onStartTrackingTouch(s: SeekBar?) {}
                        override fun onStopTrackingTouch(s: SeekBar?) {}
                    })
                    if (middlePosSlider != null) {
                        settingsLayout.addView(middlePosSlider)
                    }
                }

                settingsLayout.addView(TextView(this).apply {
                    text = "End Color"
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary))
                    setPadding(0, 16, 0, 0)
                })
                settingsLayout.addView(createColorScroll(customEndColor,
                    { c ->
                        applyCustomMultiGradient(
                            customHasMid,
                            customStartColor,
                            customMidColor,
                            c,
                            customStartPos,
                            customMidPos,
                            customEndPos
                        )
                        showEffectMenu()
                    },
                    {
                        showColorWheelDialogForProperty(customEndColor) { c ->
                            applyCustomMultiGradient(
                                customHasMid,
                                customStartColor,
                                customMidColor,
                                c,
                                customStartPos,
                                customMidPos,
                                customEndPos
                            )
                            showEffectMenu()
                        }
                    }
                ))

                endPosSlider.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        applyPortionChange(2, p, b)
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(endPosSlider)

                val currentMGAngle = stylableLayer.multiGradientAngle
                val s1 = createSlider("Angle: ${currentMGAngle.toInt()}°", currentMGAngle.toInt(), 360) {
                    stylableLayer.multiGradientAngle = it.toFloat()
                    canvasView.invalidate()
                }
                val tv1 = s1.findViewWithTag<TextView>("SLIDER_LABEL")
                s1.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.multiGradientAngle = p.toFloat()
                        tv1?.text = "Angle: $p°"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s1)
        }
        if (isEffectActive(TextEffectType.NEON)) {
                // Distance (Glow Radius)
                val currentNeonRadius = stylableLayer.neonRadius
                val s1 = createSlider("Glow Radius (Distance): ${currentNeonRadius.toInt()}", currentNeonRadius.toInt(), 100) {
                    stylableLayer.neonRadius = it.coerceAtLeast(1).toFloat()
                    canvasView.invalidate()
                }
                val tv1 = s1.findViewWithTag<TextView>("SLIDER_LABEL")
                s1.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.neonRadius = p.coerceAtLeast(1).toFloat()
                        tv1?.text = "Glow Radius (Distance): $p"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s1)

                // Alpha
                val currentAlpha = (stylableLayer.neonAlpha * 100).toInt()
                val sAlpha = createSlider("Glow Alpha: $currentAlpha%", currentAlpha, 100) {
                    stylableLayer.neonAlpha = it / 100f
                    canvasView.invalidate()
                }
                val tvAlpha = sAlpha.findViewWithTag<TextView>("SLIDER_LABEL")
                sAlpha.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.neonAlpha = p / 100f
                        tvAlpha?.text = "Glow Alpha: $p%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sAlpha)

                // Inner Strength
                val currentInner = (stylableLayer.neonInnerStrength * 10).toInt()
                val sInner = createSlider("Inner Strength: ${stylableLayer.neonInnerStrength}", currentInner, 100) {
                    stylableLayer.neonInnerStrength = it / 10f
                    canvasView.invalidate()
                }
                val tvInner = sInner.findViewWithTag<TextView>("SLIDER_LABEL")
                sInner.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        val valStr = String.format(java.util.Locale.US, "%.1f", p / 10f)
                        stylableLayer.neonInnerStrength = p / 10f
                        tvInner?.text = "Inner Strength: $valStr"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sInner)

                // Outer Strength
                val currentOuter = (stylableLayer.neonOuterStrength * 10).toInt()
                val sOuter = createSlider("Outer Strength: ${stylableLayer.neonOuterStrength}", currentOuter, 100) {
                    stylableLayer.neonOuterStrength = it / 10f
                    canvasView.invalidate()
                }
                val tvOuter = sOuter.findViewWithTag<TextView>("SLIDER_LABEL")
                sOuter.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        val valStr = String.format(java.util.Locale.US, "%.1f", p / 10f)
                        stylableLayer.neonOuterStrength = p / 10f
                        tvOuter?.text = "Outer Strength: $valStr"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sOuter)

                // Quality
                val currentQuality = (stylableLayer.neonQuality * 100).toInt()
                val sQuality = createSlider("Quality: $currentQuality%", currentQuality, 100) {
                    stylableLayer.neonQuality = it.coerceAtLeast(1) / 100f
                    canvasView.invalidate()
                }
                val tvQuality = sQuality.findViewWithTag<TextView>("SLIDER_LABEL")
                sQuality.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        val valP = p.coerceAtLeast(1)
                        stylableLayer.neonQuality = valP / 100f
                        tvQuality?.text = "Quality: $valP%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sQuality)

                // Knockout Switch
                val swKnockout = android.widget.Switch(this).apply {
                    text = "Knockout"
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary))
                    isChecked = stylableLayer.neonKnockout
                    setOnCheckedChangeListener { _, isChecked ->
                        stylableLayer.neonKnockout = isChecked
                        canvasView.invalidate()
                    }
                    setPadding(0, 10, 0, 10)
                }
                settingsLayout.addView(swKnockout)

                // Color Picker
                val tvColor = TextView(this).apply { text = "Glow Color"; setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary)); setPadding(0,16,0,0) }
                settingsLayout.addView(tvColor)
                settingsLayout.addView(createColorScroll(stylableLayer.neonColor,
                    { c -> stylableLayer.neonColor = c; canvasView.invalidate(); showEffectMenu() },
                    { showColorWheelDialogForProperty(stylableLayer.neonColor) { c -> stylableLayer.neonColor = c; canvasView.invalidate(); showEffectMenu() } }
                ))
        }
        if (isEffectActive(TextEffectType.BEVEL_EMBOSS)) {
                val sDepth = createSlider("Bevel Depth: ${stylableLayer.bevelDepth.toInt()}", stylableLayer.bevelDepth.toInt(), 30) {
                    stylableLayer.bevelDepth = it.coerceAtLeast(1).toFloat()
                    canvasView.invalidate()
                }
                val tvDepth = sDepth.findViewWithTag<TextView>("SLIDER_LABEL")
                sDepth.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.bevelDepth = p.coerceAtLeast(1).toFloat()
                        tvDepth?.text = "Bevel Depth: ${p.coerceAtLeast(1)}"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sDepth)

                val sAngle = createSlider("Light Angle: ${stylableLayer.bevelAngle}°", stylableLayer.bevelAngle, 360) {
                    stylableLayer.bevelAngle = it
                    canvasView.invalidate()
                }
                val tvAngle = sAngle.findViewWithTag<TextView>("SLIDER_LABEL")
                sAngle.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.bevelAngle = p
                        tvAngle?.text = "Light Angle: $p°"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sAngle)

                val sSoft = createSlider("Softness: ${stylableLayer.bevelSoftness.toInt()}", stylableLayer.bevelSoftness.toInt(), 15) {
                    stylableLayer.bevelSoftness = it.toFloat()
                    canvasView.invalidate()
                }
                val tvSoft = sSoft.findViewWithTag<TextView>("SLIDER_LABEL")
                sSoft.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.bevelSoftness = p.toFloat()
                        tvSoft?.text = "Softness: $p"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sSoft)

                val sHl = createSlider("Highlight: ${(stylableLayer.bevelHighlightAlpha * 100).toInt()}%", (stylableLayer.bevelHighlightAlpha * 100).toInt(), 100) {
                    stylableLayer.bevelHighlightAlpha = it / 100f
                    canvasView.invalidate()
                }
                val tvHl = sHl.findViewWithTag<TextView>("SLIDER_LABEL")
                sHl.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.bevelHighlightAlpha = p / 100f
                        tvHl?.text = "Highlight: $p%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sHl)

                val sSh = createSlider("Shadow: ${(stylableLayer.bevelShadowAlpha * 100).toInt()}%", (stylableLayer.bevelShadowAlpha * 100).toInt(), 100) {
                    stylableLayer.bevelShadowAlpha = it / 100f
                    canvasView.invalidate()
                }
                val tvSh = sSh.findViewWithTag<TextView>("SLIDER_LABEL")
                sSh.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.bevelShadowAlpha = p / 100f
                        tvSh?.text = "Shadow: $p%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sSh)
        }
        if (isEffectActive(TextEffectType.BLOCK_EXTRUDE_3D)) {
                val sDepth = createSlider("Extrude Depth: ${stylableLayer.extrudeDepth.toInt()}", stylableLayer.extrudeDepth.toInt(), 80) {
                    stylableLayer.extrudeDepth = it.coerceAtLeast(1).toFloat()
                    canvasView.invalidate()
                }
                val tvDepth = sDepth.findViewWithTag<TextView>("SLIDER_LABEL")
                sDepth.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.extrudeDepth = p.coerceAtLeast(1).toFloat()
                        tvDepth?.text = "Extrude Depth: ${p.coerceAtLeast(1)}"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sDepth)

                val sAngle = createSlider("Extrude Angle: ${stylableLayer.extrudeAngle}°", stylableLayer.extrudeAngle, 360) {
                    stylableLayer.extrudeAngle = it
                    canvasView.invalidate()
                }
                val tvAngle = sAngle.findViewWithTag<TextView>("SLIDER_LABEL")
                sAngle.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.extrudeAngle = p
                        tvAngle?.text = "Extrude Angle: $p°"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sAngle)

                val sOutW = createSlider("Extrude Outline: ${stylableLayer.extrudeOutlineWidth.toInt()}", stylableLayer.extrudeOutlineWidth.toInt(), 20) {
                    stylableLayer.extrudeOutlineWidth = it.toFloat()
                    canvasView.invalidate()
                }
                val tvOutW = sOutW.findViewWithTag<TextView>("SLIDER_LABEL")
                sOutW.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.extrudeOutlineWidth = p.toFloat()
                        tvOutW?.text = "Extrude Outline: $p"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sOutW)

                val tvExtColor = TextView(this).apply { text = "Extrude Color"; setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary)); setPadding(0,12,0,0) }
                settingsLayout.addView(tvExtColor)
                settingsLayout.addView(createColorScroll(stylableLayer.extrudeColor,
                    { c -> stylableLayer.extrudeColor = c; canvasView.invalidate(); showEffectMenu() },
                    { showColorWheelDialogForProperty(stylableLayer.extrudeColor) { c -> stylableLayer.extrudeColor = c; canvasView.invalidate(); showEffectMenu() } }
                ))

                val tvOutColor = TextView(this).apply { text = "Outline Color"; setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary)); setPadding(0,12,0,0) }
                settingsLayout.addView(tvOutColor)
                settingsLayout.addView(createColorScroll(stylableLayer.extrudeOutlineColor,
                    { c -> stylableLayer.extrudeOutlineColor = c; canvasView.invalidate(); showEffectMenu() },
                    { showColorWheelDialogForProperty(stylableLayer.extrudeOutlineColor) { c -> stylableLayer.extrudeOutlineColor = c; canvasView.invalidate(); showEffectMenu() } }
                ))
        }
        if (isEffectActive(TextEffectType.INK_BLEED)) {
                val sInt = createSlider("Bleed Intensity: ${stylableLayer.inkBleedIntensity.toInt()}", stylableLayer.inkBleedIntensity.toInt(), 25) {
                    stylableLayer.inkBleedIntensity = it.coerceAtLeast(1).toFloat()
                    canvasView.invalidate()
                }
                val tvInt = sInt.findViewWithTag<TextView>("SLIDER_LABEL")
                sInt.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.inkBleedIntensity = p.coerceAtLeast(1).toFloat()
                        tvInt?.text = "Bleed Intensity: ${p.coerceAtLeast(1)}"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sInt)

                val sRough = createSlider("Roughness: ${stylableLayer.inkBleedRoughness.toInt()}", stylableLayer.inkBleedRoughness.toInt(), 20) {
                    stylableLayer.inkBleedRoughness = it.coerceAtLeast(1).toFloat()
                    canvasView.invalidate()
                }
                val tvRough = sRough.findViewWithTag<TextView>("SLIDER_LABEL")
                sRough.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.inkBleedRoughness = p.coerceAtLeast(1).toFloat()
                        tvRough?.text = "Roughness: ${p.coerceAtLeast(1)}"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sRough)

                val btnSeed = android.widget.Button(this).apply {
                    text = "Randomize Ink Seed"
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                    background = GradientDrawable().apply { setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor)); setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor)); cornerRadius = dpToPx(8).toFloat() }
                    setOnClickListener {
                        stylableLayer.inkBleedSeed = java.util.Random().nextInt(100000)
                        canvasView.invalidate()
                    }
                }
                settingsLayout.addView(btnSeed)
        }
        if (isEffectActive(TextEffectType.GLITCH)) {
                val currentGlitchInt = stylableLayer.glitchIntensity
                val s1 = createSlider("Intensity: ${(currentGlitchInt * 100).toInt()}%", (currentGlitchInt * 100).toInt(), 200) {
                    stylableLayer.glitchIntensity = it / 100f
                    canvasView.invalidate()
                }
                val tv1 = s1.findViewWithTag<TextView>("SLIDER_LABEL")
                s1.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.glitchIntensity = p / 100f
                        tv1?.text = "Intensity: $p%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s1)
                val btnSeed = android.widget.Button(this).apply {
                    text = "Randomize Glitch Seed"
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                    background = GradientDrawable().apply { setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor)); setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor)); cornerRadius = dpToPx(8).toFloat() }
                    setOnClickListener {
                        stylableLayer.glitchSeed = java.util.Random().nextInt(10000).toLong()
                        canvasView.invalidate()
                    }
                }
                settingsLayout.addView(btnSeed)
        }
        if (isEffectActive(TextEffectType.GLITCH2)) {
                val currentAmount = stylableLayer.glitchAmount
                val s1 = createSlider("Amount: ${currentAmount.toInt()}%", currentAmount.toInt().coerceIn(0, 100), 100) {
                    stylableLayer.glitchAmount = it.toFloat()
                    canvasView.invalidate()
                }
                val tv1 = s1.findViewWithTag<TextView>("SLIDER_LABEL")
                s1.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.glitchAmount = p.toFloat()
                        tv1?.text = "Amount: $p%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s1)

                val currentDistance = stylableLayer.glitchDistance
                val s2 = createSlider("Distance: ${currentDistance.toInt()} px", currentDistance.toInt().coerceIn(0, 100), 100) {
                    stylableLayer.glitchDistance = it.toFloat()
                    canvasView.invalidate()
                }
                val tv2 = s2.findViewWithTag<TextView>("SLIDER_LABEL")
                s2.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.glitchDistance = p.toFloat()
                        tv2?.text = "Distance: $p px"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s2)

                val currentDirection = stylableLayer.glitchDirection
                val s3 = createSlider("Direction: ${currentDirection.toInt()}°", currentDirection.toInt().coerceIn(0, 360), 360) {
                    stylableLayer.glitchDirection = it.toFloat()
                    canvasView.invalidate()
                }
                val tv3 = s3.findViewWithTag<TextView>("SLIDER_LABEL")
                s3.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.glitchDirection = p.toFloat()
                        tv3?.text = "Direction: $p°"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s3)

                val btnSeed = android.widget.Button(this).apply {
                    text = "Randomize Glitch Seed"
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                    background = GradientDrawable().apply { setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor)); setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor)); cornerRadius = dpToPx(8).toFloat() }
                    setOnClickListener {
                        stylableLayer.glitchSeed = java.util.Random().nextInt(10000).toLong()
                        canvasView.invalidate()
                    }
                }
                settingsLayout.addView(btnSeed)
        }
        if (isEffectActive(TextEffectType.PIXELATION)) {
                val currentPixelSize = stylableLayer.pixelBlockSize
                val s1 = createSlider("Block Size: ${currentPixelSize.toInt()}", currentPixelSize.toInt().coerceIn(1, 50), 50) {
                    stylableLayer.pixelBlockSize = it.coerceAtLeast(1).toFloat()
                    canvasView.invalidate()
                }
                val tv1 = s1.findViewWithTag<TextView>("SLIDER_LABEL")
                s1.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.pixelBlockSize = p.coerceAtLeast(1).toFloat()
                        tv1?.text = "Block Size: $p"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s1)
        }
        if (isEffectActive(TextEffectType.CHROMATIC_ABERRATION) || isEffectActive(TextEffectType.CHROMATIC_ABERRATION_2)) {
                // Shader Version Toggle: Shader 1 vs Shader 2
                val shaderRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, 4, 0, 12)
                }
                val shaderLabel = TextView(this).apply {
                    text = "Shader:"
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                    textSize = 12f
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { setMargins(0, 0, 16, 0) }
                }
                shaderRow.addView(shaderLabel)

                val currentBlur = stylableLayer.chromaticBlur
                val s3 = createSlider("Blur: ${currentBlur.toInt()}", currentBlur.toInt(), 30) {
                    stylableLayer.chromaticBlur = it.toFloat()
                    canvasView.invalidate()
                }
                val tv3 = s3.findViewWithTag<TextView>("SLIDER_LABEL")
                s3.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.chromaticBlur = p.toFloat()
                        tv3?.text = "Blur: $p"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })

                var btnChromaticShader1Ref: android.widget.Button? = null
                var btnChromaticShader2Ref: android.widget.Button? = null

                fun normalizeChromaticSlot() {
                    if (stylableLayer.currentEffect == TextEffectType.CHROMATIC_ABERRATION_2) stylableLayer.currentEffect = TextEffectType.CHROMATIC_ABERRATION
                    if (stylableLayer.secondaryEffect == TextEffectType.CHROMATIC_ABERRATION_2) stylableLayer.secondaryEffect = TextEffectType.CHROMATIC_ABERRATION
                    if (stylableLayer.tertiaryEffect == TextEffectType.CHROMATIC_ABERRATION_2) stylableLayer.tertiaryEffect = TextEffectType.CHROMATIC_ABERRATION
                }

                fun updateChromaticShaderButtons() {
                    val isV2 = stylableLayer.chromaticShaderVersion == 2 || isEffectActive(TextEffectType.CHROMATIC_ABERRATION_2)
                    val isV1 = !isV2
                    btnChromaticShader1Ref?.apply {
                        setTextColor(if (isV1) Color.CYAN else Color.WHITE)
                        background = GradientDrawable().apply {
                            setColor(if (isV1) Color.parseColor("#3300FFFF") else Color.parseColor("#333333"))
                            cornerRadius = dpToPx(8).toFloat()
                            if (isV1) setStroke(dpToPx(1), Color.CYAN)
                        }
                    }
                    btnChromaticShader2Ref?.apply {
                        setTextColor(if (isV2) Color.CYAN else Color.WHITE)
                        background = GradientDrawable().apply {
                            setColor(if (isV2) Color.parseColor("#3300FFFF") else Color.parseColor("#333333"))
                            cornerRadius = dpToPx(8).toFloat()
                            if (isV2) setStroke(dpToPx(1), Color.CYAN)
                        }
                    }
                    s3.visibility = if (isV2) View.VISIBLE else View.GONE
                }

                val btnChromaticShader1 = android.widget.Button(this).apply {
                    text = "Shader 1"
                    textSize = 11f
                    isAllCaps = false
                    layoutParams = LinearLayout.LayoutParams(dpToPx(90), dpToPx(36)).apply {
                        setMargins(0, 0, 8, 0)
                    }
                    setOnClickListener {
                        normalizeChromaticSlot()
                        stylableLayer.chromaticShaderVersion = 1
                        updateChromaticShaderButtons()
                        canvasView.invalidate()
                    }
                }
                btnChromaticShader1Ref = btnChromaticShader1
                shaderRow.addView(btnChromaticShader1)

                val btnChromaticShader2 = android.widget.Button(this).apply {
                    text = "Shader 2"
                    textSize = 11f
                    isAllCaps = false
                    layoutParams = LinearLayout.LayoutParams(dpToPx(90), dpToPx(36))
                    setOnClickListener {
                        normalizeChromaticSlot()
                        stylableLayer.chromaticShaderVersion = 2
                        if (stylableLayer.chromaticShift == 0f) stylableLayer.chromaticShift = 7f
                        if (stylableLayer.chromaticBlur == 0f) {
                            stylableLayer.chromaticBlur = 8f
                            s3.findViewWithTag<SeekBar>("SLIDER_BAR")?.progress = 8
                            tv3?.text = "Blur: 8"
                        }
                        updateChromaticShaderButtons()
                        canvasView.invalidate()
                    }
                }
                btnChromaticShader2Ref = btnChromaticShader2
                shaderRow.addView(btnChromaticShader2)

                updateChromaticShaderButtons()
                settingsLayout.addView(shaderRow)

                // Chromatic Palette Control
                val scrollPalette = HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                }

                val paletteContainer = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                }
                scrollPalette.addView(paletteContainer)

                data class ChromaticPaletteItem(val name: String, val colors: IntArray)
                val palettes = listOf(
                    ChromaticPaletteItem("Optical RGB", intArrayOf(0xFF0040FF.toInt(), 0xFFFF1A00.toInt(), 0xFF00FF40.toInt())),
                    ChromaticPaletteItem("Standar", intArrayOf(0xFF00FFFF.toInt(), 0xFFFFFF00.toInt(), 0xFFFF00FF.toInt())),
                    ChromaticPaletteItem("Standar 2", intArrayOf(0xFFFF0000.toInt(), 0xFF0000FF.toInt(), 0xFF00FF00.toInt())),
                    ChromaticPaletteItem("Melancholy", intArrayOf(0xFF4A6984.toInt(), 0xFF7BA4B6.toInt(), 0xFFB3A1C6.toInt())),
                    ChromaticPaletteItem("Thriller", intArrayOf(0xFF8B0000.toInt(), 0xFF556B2F.toInt(), 0xFF4B0082.toInt())),
                    ChromaticPaletteItem("Romantic", intArrayOf(0xFFFF69B4.toInt(), 0xFFFFB6C1.toInt(), 0xFF87CEFA.toInt())),
                    ChromaticPaletteItem("Action", intArrayOf(0xFFFF2400.toInt(), 0xFFFFA500.toInt(), 0xFF00FFFF.toInt())),
                    ChromaticPaletteItem("Nostalgia", intArrayOf(0xFF8B5A2B.toInt(), 0xFFDAA520.toInt(), 0xFF8F9779.toInt()))
                )

                for (p in palettes) {
                    val btn = android.widget.Button(this).apply {
                        text = p.name
                        setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                        textSize = 10f
                        background = GradientDrawable().apply {
                            orientation = GradientDrawable.Orientation.LEFT_RIGHT
                            colors = p.colors
                            cornerRadius = dpToPx(16).toFloat()
                            setStroke(dpToPx(1), Color.WHITE)
                        }
                        layoutParams = LinearLayout.LayoutParams(dpToPx(80), dpToPx(40)).apply {
                            setMargins(4,0,4,0)
                        }
                        setOnClickListener {
                            stylableLayer.chromaticColors = p.colors
                            canvasView.invalidate()
                        }
                    }
                    paletteContainer.addView(btn)
                }

                val customContainer = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(4, 0, 4, 0)
                }

                val customLabel = TextView(this).apply {
                    text = "Custom: "
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                    textSize = 10f
                    setPadding(8, 0, 8, 0)
                }
                customContainer.addView(customLabel)

                for (i in 0..2) {
                    val colorBtn = android.widget.ImageView(this).apply {
                        layoutParams = LinearLayout.LayoutParams(dpToPx(30), dpToPx(30)).apply {
                            setMargins(4, 0, 4, 0)
                        }
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(stylableLayer.chromaticColors[i])
                            setStroke(dpToPx(1), Color.WHITE)
                        }
                        setOnClickListener { btn ->
                            showColorWheelDialogForProperty(stylableLayer.chromaticColors[i]) { pickedColor ->
                                stylableLayer.chromaticColors[i] = pickedColor
                                (btn.background as GradientDrawable).setColor(pickedColor)
                                canvasView.invalidate()
                                showEffectMenu()
                            }
                        }
                    }
                    customContainer.addView(colorBtn)
                }

                paletteContainer.addView(customContainer)

                settingsLayout.addView(TextView(this).apply { text = "Select Palette"; setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary)) })
                settingsLayout.addView(scrollPalette)

                val currentShift = stylableLayer.chromaticShift
                val s1 = createSlider("Shift: ${currentShift.toInt()}", currentShift.toInt(), 50) {
                    stylableLayer.chromaticShift = it.toFloat()
                    canvasView.invalidate()
                }
                val tv1 = s1.findViewWithTag<TextView>("SLIDER_LABEL")
                s1.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.chromaticShift = p.toFloat()
                        tv1?.text = "Shift: $p"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s1)

                val currentAngle = stylableLayer.chromaticAngle
                val s2 = createSlider("Angle: ${currentAngle.toInt()}°", currentAngle.toInt(), 360) {
                    stylableLayer.chromaticAngle = it.toFloat()
                    canvasView.invalidate()
                }
                val tv2 = s2.findViewWithTag<TextView>("SLIDER_LABEL")
                s2.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.chromaticAngle = p.toFloat()
                        tv2?.text = "Angle: $p°"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s2)

                settingsLayout.addView(s3)
        }

        if (isEffectActive(TextEffectType.TEXT_DECAY)) {
                val currentIntensity = stylableLayer.decayIntensity
                val s1 = createSlider("Intensity: ${(currentIntensity * 100).toInt()}%", (currentIntensity * 100).toInt(), 100) {
                    stylableLayer.decayIntensity = it / 100f
                    canvasView.invalidate()
                }
                val tv1 = s1.findViewWithTag<TextView>("SLIDER_LABEL")
                s1.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.decayIntensity = p / 100f
                        tv1?.text = "Intensity: $p%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s1)

                val currentFading = stylableLayer.decayFadingLevel
                val s2 = createSlider("Fading Level: ${(currentFading * 100).toInt()}%", (currentFading * 100).toInt(), 100) {
                    stylableLayer.decayFadingLevel = it / 100f
                    canvasView.invalidate()
                }
                val tv2 = s2.findViewWithTag<TextView>("SLIDER_LABEL")
                s2.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.decayFadingLevel = p / 100f
                        tv2?.text = "Fading Level: $p%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s2)

                val btnSeed = android.widget.Button(this).apply {
                    text = "Randomize Decay Seed"
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                    background = GradientDrawable().apply { setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor)); setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor)); cornerRadius = dpToPx(8).toFloat() }
                    setOnClickListener {
                        stylableLayer.decaySeed = java.util.Random().nextInt(10000).toLong()
                        canvasView.invalidate()
                    }
                }
                settingsLayout.addView(btnSeed)
        }

        if (isEffectActive(TextEffectType.TWIST)) {
                // Angle: -10 to 10. Slider from 0 to 200. Progress = (angle + 10) * 10
                val currentAngle = stylableLayer.twistAngle
                val initialProgress = ((currentAngle + 10f) * 10f).toInt().coerceIn(0, 200)
                val s1 = createSlider("Angle: ${String.format("%.1f", currentAngle)} rad", initialProgress, 200) { }
                val tv1 = s1.findViewWithTag<TextView>("SLIDER_LABEL")
                s1.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        val angle = (p / 10f) - 10f
                        stylableLayer.twistAngle = angle
                        tv1?.text = "Angle: ${String.format("%.1f", angle)} rad"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s1)

                // Radius: 10 to 1000
                val currentRadius = stylableLayer.twistRadius
                val s2 = createSlider("Radius: ${currentRadius.toInt()} px", currentRadius.toInt(), 1000) { }
                val tv2 = s2.findViewWithTag<TextView>("SLIDER_LABEL")
                s2.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        val r = p.coerceAtLeast(10)
                        stylableLayer.twistRadius = r.toFloat()
                        tv2?.text = "Radius: $r px"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s2)

                // Offset X: -300 to 300. Progress = offsetX + 300
                val currentOffsetX = stylableLayer.twistOffsetX
                val initialXProgress = (currentOffsetX + 300f).toInt().coerceIn(0, 600)
                val s3 = createSlider("Offset X: ${currentOffsetX.toInt()} px", initialXProgress, 600) { }
                val tv3 = s3.findViewWithTag<TextView>("SLIDER_LABEL")
                s3.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        val ox = p - 300
                        stylableLayer.twistOffsetX = ox.toFloat()
                        tv3?.text = "Offset X: $ox px"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s3)

                // Offset Y: -300 to 300. Progress = offsetY + 300
                val currentOffsetY = stylableLayer.twistOffsetY
                val initialYProgress = (currentOffsetY + 300f).toInt().coerceIn(0, 600)
                val s4 = createSlider("Offset Y: ${currentOffsetY.toInt()} px", initialYProgress, 600) { }
                val tv4 = s4.findViewWithTag<TextView>("SLIDER_LABEL")
                s4.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        val oy = p - 300
                        stylableLayer.twistOffsetY = oy.toFloat()
                        tv4?.text = "Offset Y: $oy px"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s4)
        }

        if (isEffectActive(TextEffectType.BULGE_PINCH)) {
                // Center X: 0% to 100%
                val currentCX = stylableLayer.bulgeCenterX
                val s1 = createSlider("Center X: ${(currentCX * 100).toInt()}%", (currentCX * 100).toInt(), 100) { }
                val tv1 = s1.findViewWithTag<TextView>("SLIDER_LABEL")
                s1.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        val cx = p / 100f
                        stylableLayer.bulgeCenterX = cx
                        tv1?.text = "Center X: $p%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s1)

                // Center Y: 0% to 100%
                val currentCY = stylableLayer.bulgeCenterY
                val s2 = createSlider("Center Y: ${(currentCY * 100).toInt()}%", (currentCY * 100).toInt(), 100) { }
                val tv2 = s2.findViewWithTag<TextView>("SLIDER_LABEL")
                s2.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        val cy = p / 100f
                        stylableLayer.bulgeCenterY = cy
                        tv2?.text = "Center Y: $p%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s2)

                // Radius: 10 to 1000
                val currentRadius = stylableLayer.bulgeRadius
                val s3 = createSlider("Radius: ${currentRadius.toInt()} px", currentRadius.toInt(), 1000) { }
                val tv3 = s3.findViewWithTag<TextView>("SLIDER_LABEL")
                s3.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        val r = p.coerceAtLeast(10)
                        stylableLayer.bulgeRadius = r.toFloat()
                        tv3?.text = "Radius: $r px"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s3)

                // Strength: -1.0 to 1.0. Slider from 0 to 200. Progress = (strength + 1) * 100
                val currentStrength = stylableLayer.bulgeStrength
                val initialProgress = ((currentStrength + 1f) * 100f).toInt().coerceIn(0, 200)
                val s4 = createSlider("Strength: ${String.format("%.2f", currentStrength)}", initialProgress, 200) { }
                val tv4 = s4.findViewWithTag<TextView>("SLIDER_LABEL")
                s4.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        val strength = (p / 100f) - 1f
                        stylableLayer.bulgeStrength = strength
                        tv4?.text = "Strength: ${String.format("%.2f", strength)}"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s4)
        }

        if (isEffectActive(TextEffectType.REFLECTION)) {
                // Mirror Switch
                val rowMirror = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, 16, 0, 16)
                }
                val tvMirror = TextView(this).apply {
                    text = "Mirror Reflection"
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                val swMirror = android.widget.Switch(this).apply {
                    isChecked = stylableLayer.reflectionMirror
                    setOnCheckedChangeListener { _, checked ->
                        stylableLayer.reflectionMirror = checked
                        canvasView.invalidate()
                    }
                }
                rowMirror.addView(tvMirror)
                rowMirror.addView(swMirror)
                settingsLayout.addView(rowMirror)

                // Alpha Start: 0% to 100%
                val currentAStart = stylableLayer.reflectionAlphaStart
                val s1 = createSlider("Alpha Start: ${(currentAStart * 100).toInt()}%", (currentAStart * 100).toInt(), 100) { }
                val tv1 = s1.findViewWithTag<TextView>("SLIDER_LABEL")
                s1.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.reflectionAlphaStart = p / 100f
                        tv1?.text = "Alpha Start: $p%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s1)

                // Alpha End: 0% to 100%
                val currentAEnd = stylableLayer.reflectionAlphaEnd
                val s2 = createSlider("Alpha End: ${(currentAEnd * 100).toInt()}%", (currentAEnd * 100).toInt(), 100) { }
                val tv2 = s2.findViewWithTag<TextView>("SLIDER_LABEL")
                s2.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.reflectionAlphaEnd = p / 100f
                        tv2?.text = "Alpha End: $p%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s2)

                // Amplitude Start: 0 to 100
                val currentAmpStart = stylableLayer.reflectionAmplitudeStart
                val s3 = createSlider("Amplitude Start: ${currentAmpStart.toInt()} px", currentAmpStart.toInt(), 100) { }
                val tv3 = s3.findViewWithTag<TextView>("SLIDER_LABEL")
                s3.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.reflectionAmplitudeStart = p.toFloat()
                        tv3?.text = "Amplitude Start: $p px"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s3)

                // Amplitude End: 0 to 100
                val currentAmpEnd = stylableLayer.reflectionAmplitudeEnd
                val s4 = createSlider("Amplitude End: ${currentAmpEnd.toInt()} px", currentAmpEnd.toInt(), 100) { }
                val tv4 = s4.findViewWithTag<TextView>("SLIDER_LABEL")
                s4.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.reflectionAmplitudeEnd = p.toFloat()
                        tv4?.text = "Amplitude End: $p px"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s4)

                // Boundary: 0% to 100%
                val currentBoundary = stylableLayer.reflectionBoundary
                val s5 = createSlider("Boundary: ${(currentBoundary * 100).toInt()}%", (currentBoundary * 100).toInt(), 100) { }
                val tv5 = s5.findViewWithTag<TextView>("SLIDER_LABEL")
                s5.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.reflectionBoundary = p / 100f
                        tv5?.text = "Boundary: $p%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s5)

                // Wavelength Start: 10 to 500
                val currentWaveStart = stylableLayer.reflectionWavelengthStart
                val s6 = createSlider("Wavelength Start: ${currentWaveStart.toInt()} px", currentWaveStart.toInt(), 500) { }
                val tv6 = s6.findViewWithTag<TextView>("SLIDER_LABEL")
                s6.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        val w = p.coerceAtLeast(10)
                        stylableLayer.reflectionWavelengthStart = w.toFloat()
                        tv6?.text = "Wavelength Start: $w px"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s6)

                // Wavelength End: 10 to 500
                val currentWaveEnd = stylableLayer.reflectionWavelengthEnd
                val s7 = createSlider("Wavelength End: ${currentWaveEnd.toInt()} px", currentWaveEnd.toInt(), 500) { }
                val tv7 = s7.findViewWithTag<TextView>("SLIDER_LABEL")
                s7.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        val w = p.coerceAtLeast(10)
                        stylableLayer.reflectionWavelengthEnd = w.toFloat()
                        tv7?.text = "Wavelength End: $w px"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s7)

                // Time: 0 to 100
                val currentTime = stylableLayer.reflectionTime
                val s8 = createSlider("Time: ${String.format("%.1f", currentTime)}", (currentTime * 10f).toInt().coerceIn(0, 100), 100) { }
                val tv8 = s8.findViewWithTag<TextView>("SLIDER_LABEL")
                s8.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        val t = p / 10f
                        stylableLayer.reflectionTime = t
                        tv8?.text = "Time: ${String.format("%.1f", t)}"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s8)

                // Reflection Blur Strength: 0 to 50 px
                val currentBlur = stylableLayer.reflectionBlur
                val s9 = createSlider("Reflection Blur Strength: ${currentBlur.toInt()} px", currentBlur.toInt().coerceIn(0, 50), 50) { }
                val tv9 = s9.findViewWithTag<TextView>("SLIDER_LABEL")
                s9.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.reflectionBlur = p.toFloat()
                        tv9?.text = "Reflection Blur Strength: $p px"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s9)
        }

        if (isEffectActive(TextEffectType.ZOOM_BLUR)) {
                // Strength: 0.0 to 1.0 (default 0.1)
                val currentStr = stylableLayer.zoomBlurStrength
                val s1 = createSlider("Strength: ${(currentStr * 100).toInt()}%", (currentStr * 100).toInt(), 100) { }
                val tv1 = s1.findViewWithTag<TextView>("SLIDER_LABEL")
                s1.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.zoomBlurStrength = p / 100f
                        tv1?.text = "Strength: $p%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s1)

                // Inner Radius: 0 to 500 (default 0)
                val currentInner = stylableLayer.zoomBlurInnerRadius
                val s2 = createSlider("Inner Radius: ${currentInner.toInt()}", currentInner.toInt(), 500) { }
                val tv2 = s2.findViewWithTag<TextView>("SLIDER_LABEL")
                s2.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.zoomBlurInnerRadius = p.toFloat()
                        tv2?.text = "Inner Radius: $p"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s2)

                // Radius: -1 to 1000 (represented on slider as 0 to 1000, where 0 -> -1f)
                val currentRad = stylableLayer.zoomBlurRadius
                val initialRadProgress = if (currentRad < 0f) 0 else currentRad.toInt()
                val s3 = createSlider(
                    if (currentRad < 0f) "Radius: Max" else "Radius: ${currentRad.toInt()}",
                    initialRadProgress,
                    1000
                ) { }
                val tv3 = s3.findViewWithTag<TextView>("SLIDER_LABEL")
                s3.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        val radVal = if (p == 0) -1f else p.toFloat()
                        stylableLayer.zoomBlurRadius = radVal
                        tv3?.text = if (radVal < 0f) "Radius: Max" else "Radius: $p"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s3)

                // Center X: 0% to 100% (default 50%)
                val currentCX = stylableLayer.zoomBlurCenterX
                val s4 = createSlider("Center X: ${(currentCX * 100).toInt()}%", (currentCX * 100).toInt(), 100) { }
                val tv4 = s4.findViewWithTag<TextView>("SLIDER_LABEL")
                s4.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.zoomBlurCenterX = p / 100f
                        tv4?.text = "Center X: $p%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s4)

                // Center Y: 0% to 100% (default 50%)
                val currentCY = stylableLayer.zoomBlurCenterY
                val s5 = createSlider("Center Y: ${(currentCY * 100).toInt()}%", (currentCY * 100).toInt(), 100) { }
                val tv5 = s5.findViewWithTag<TextView>("SLIDER_LABEL")
                s5.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.zoomBlurCenterY = p / 100f
                        tv5?.text = "Center Y: $p%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s5)
        }

        if (isEffectActive(TextEffectType.SPEED_LINE)) {
                // Type Spinner: Radial, Linear
                val tvTypeLabel = TextView(this).apply { text = "Type"; setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary)); setPadding(0, 16, 0, 8) }
                settingsLayout.addView(tvTypeLabel)

                val spinnerType = android.widget.Spinner(this)
                val typeOptions = listOf("Radial", "Linear")
                val typeValueOptions = listOf("RADIAL", "LINEAR")
                val typeAdapter = android.widget.ArrayAdapter(this, R.layout.item_spinner, typeOptions)
                typeAdapter.setDropDownViewResource(R.layout.item_spinner_dropdown)
                spinnerType.adapter = typeAdapter
                spinnerType.setSelection(typeValueOptions.indexOf(stylableLayer.speedLineType).coerceAtLeast(0))
                spinnerType.onItemSelectedListener = object: android.widget.AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                        val newType = typeValueOptions[position]
                        if (stylableLayer.speedLineType != newType) {
                            stylableLayer.speedLineType = newType
                            canvasView.invalidate()
                            showEffectMenu() // Refresh menu to show/hide Angle slider
                        }
                    }
                    override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
                }
                settingsLayout.addView(spinnerType)

                // Slider: Width (10 to 3000)
                val currentWidth = stylableLayer.speedLineWidth
                val sWidth = createSlider("Width: ${currentWidth.toInt()} px", currentWidth.toInt().coerceIn(10, 3000), 3000) { }
                val tvWidth = sWidth.findViewWithTag<TextView>("SLIDER_LABEL")
                sWidth.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        val w = p.coerceAtLeast(10)
                        stylableLayer.speedLineWidth = w.toFloat()
                        tvWidth?.text = "Width: $w px"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sWidth)

                // Slider: Height (10 to 3000)
                val currentHeight = stylableLayer.speedLineHeight
                val sHeight = createSlider("Height: ${currentHeight.toInt()} px", currentHeight.toInt().coerceIn(10, 3000), 3000) { }
                val tvHeight = sHeight.findViewWithTag<TextView>("SLIDER_LABEL")
                sHeight.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        val h = p.coerceAtLeast(10)
                        stylableLayer.speedLineHeight = h.toFloat()
                        tvHeight?.text = "Height: $h px"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sHeight)

                // Slider: Number of lines (1 to 200)
                val currentCount = stylableLayer.speedLineCount
                val sCount = createSlider("Number of lines: $currentCount", currentCount.coerceIn(1, 200), 200) { }
                val tvCount = sCount.findViewWithTag<TextView>("SLIDER_LABEL")
                sCount.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        val count = p.coerceAtLeast(1)
                        stylableLayer.speedLineCount = count
                        tvCount?.text = "Number of lines: $count"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sCount)

                // Slider: Line thickness (0.1 to 50.0). Slider from 1 to 500 (progress / 10f)
                val currentThickness = stylableLayer.speedLineThickness
                val initialThicknessProgress = (currentThickness * 10f).toInt().coerceIn(1, 500)
                val sThickness = createSlider("Line thickness: ${String.format("%.1f", currentThickness)} px", initialThicknessProgress, 500) { }
                val tvThickness = sThickness.findViewWithTag<TextView>("SLIDER_LABEL")
                sThickness.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        val t = p.coerceAtLeast(1) / 10f
                        stylableLayer.speedLineThickness = t
                        tvThickness?.text = "Line thickness: ${String.format("%.1f", t)} px"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sThickness)

                // Slider: Line length (1 to max width canvas)
                val maxLineLength = canvasView.canvasWidth.coerceAtLeast(1)
                val currentLength = stylableLayer.speedLineLength
                val sLength = createSlider("Line length: ${currentLength.toInt()} px", currentLength.toInt().coerceIn(1, maxLineLength), maxLineLength) { }
                val tvLength = sLength.findViewWithTag<TextView>("SLIDER_LABEL")
                sLength.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        val l = p.coerceAtLeast(1)
                        stylableLayer.speedLineLength = l.toFloat()
                        tvLength?.text = "Line length: $l px"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sLength)

                // Slider: Additional lines per line (0 to 50)
                val currentAdditional = stylableLayer.speedLineAdditional
                val sAdditional = createSlider("Additional lines per line: $currentAdditional", currentAdditional.coerceIn(0, 50), 50) { }
                val tvAdditional = sAdditional.findViewWithTag<TextView>("SLIDER_LABEL")
                sAdditional.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.speedLineAdditional = p
                        tvAdditional?.text = "Additional lines per line: $p"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sAdditional)

                // Angle (khusus Linear) (-180 to 180). Progress from 0 to 360, mapped as progress - 180
                if (stylableLayer.speedLineType == "LINEAR") {
                    val currentAngle = stylableLayer.speedLineAngle
                    val initialAngleProgress = (currentAngle + 180f).toInt().coerceIn(0, 360)
                    val sAngle = createSlider("Angle: ${currentAngle.toInt()}°", initialAngleProgress, 360) { }
                    val tvAngle = sAngle.findViewWithTag<TextView>("SLIDER_LABEL")
                    sAngle.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                            val angle = p - 180
                            stylableLayer.speedLineAngle = angle.toFloat()
                            tvAngle?.text = "Angle: $angle°"
                            canvasView.invalidate()
                        }
                        override fun onStartTrackingTouch(s: SeekBar?) {}
                        override fun onStopTrackingTouch(s: SeekBar?) {}
                    })
                    settingsLayout.addView(sAngle)
                }

                // Palette warna untuk Line color
                val tvColor = TextView(this).apply { text = "Line Color"; setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary)); setPadding(0, 16, 0, 8) }
                settingsLayout.addView(tvColor)
                settingsLayout.addView(createColorScroll(stylableLayer.speedLineColor,
                    { c -> stylableLayer.speedLineColor = c; canvasView.invalidate(); showEffectMenu() },
                    { showColorWheelDialogForProperty(stylableLayer.speedLineColor) { c -> stylableLayer.speedLineColor = c; canvasView.invalidate(); showEffectMenu() } }
                ))

                // Seed randomizer button (to change seed and generate different random speedlines)
                val btnSeed = android.widget.Button(this).apply {
                    text = "Randomize Lines"
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                    background = GradientDrawable().apply { setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor)); setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor)); cornerRadius = dpToPx(8).toFloat() }
                    setOnClickListener {
                        stylableLayer.effectSeed = java.util.Random().nextInt(100000).toLong()
                        canvasView.invalidate()
                    }
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        setMargins(0, dpToPx(16), 0, 0)
                    }
                }
                settingsLayout.addView(btnSeed)
        }

        if (isEffectActive(TextEffectType.WOOD_SCRATCH)) {
                // Slider: Intensity (0 to 400%)
                val currentIntensity = stylableLayer.woodScratchIntensity
                val s1 = createSlider("Intensity: ${(currentIntensity * 100).toInt()}%", (currentIntensity * 100).toInt(), 400) { p ->
                    stylableLayer.woodScratchIntensity = p / 100f
                    canvasView.invalidate()
                }
                val tv1 = s1.findViewWithTag<TextView>("SLIDER_LABEL")
                s1.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.woodScratchIntensity = p / 100f
                        tv1?.text = "Intensity: $p%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(s1)

                // Title: Scratch Color
                val tvColorLabel = TextView(this).apply { text = "Scratch Color"; setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary)); setPadding(0, 16, 0, 8) }
                settingsLayout.addView(tvColorLabel)

                // Row for Cutout (Transparent) option + Custom Color Picker
                val colorContainer = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }

                val btnTransparent = android.widget.Button(this).apply {
                    text = "Cutout (Transparent)"
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                    textSize = 12f
                    background = GradientDrawable().apply {
                        setColor(if (stylableLayer.woodScratchColor == Color.TRANSPARENT) Color.parseColor("#BB86FC") else com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor)); setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                        cornerRadius = dpToPx(8).toFloat()
                    }
                    setOnClickListener {
                        stylableLayer.woodScratchColor = Color.TRANSPARENT
                        canvasView.invalidate()
                        showEffectMenu() // refresh to show updated selection
                    }
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        setMargins(0, 0, dpToPx(8), 0)
                    }
                }
                colorContainer.addView(btnTransparent)

                // Create the color scroll. If woodScratchColor is transparent, pass default/black to the palette highlight
                val displayColor = if (stylableLayer.woodScratchColor == Color.TRANSPARENT) Color.BLACK else stylableLayer.woodScratchColor
                val colorScroll = createColorScroll(displayColor,
                    { c -> stylableLayer.woodScratchColor = c; canvasView.invalidate(); showEffectMenu() },
                    { showColorWheelDialogForProperty(displayColor) { c -> stylableLayer.woodScratchColor = c; canvasView.invalidate(); showEffectMenu() } }
                )
                colorContainer.addView(colorScroll)
                settingsLayout.addView(colorContainer)

                // Seed randomizer button
                val btnScratchSeed = android.widget.Button(this).apply {
                    text = "Randomize Scratches"
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                    background = GradientDrawable().apply { setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor)); setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor)); cornerRadius = dpToPx(8).toFloat() }
                    setOnClickListener {
                        stylableLayer.woodScratchSeed = java.util.Random().nextLong()
                        canvasView.invalidate()
                    }
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        setMargins(0, dpToPx(16), 0, 0)
                    }
                }
                settingsLayout.addView(btnScratchSeed)
        }

        if (isEffectActive(TextEffectType.NOISE)) {
                val primaryTextColor = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary)
                val secondaryTextColor = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary)

                // Noise Type Spinner
                val tvNoiseType = TextView(this).apply { text = "Noise Type"; setTextColor(primaryTextColor); setPadding(0, 16, 0, 8) }
                settingsLayout.addView(tvNoiseType)
                val spinnerNoiseType = android.widget.Spinner(this)
                val noiseTypeAdapter = android.widget.ArrayAdapter(this, R.layout.item_spinner, com.astral.typer.utils.NoiseHelper.NOISE_TYPE_NAMES)
                noiseTypeAdapter.setDropDownViewResource(R.layout.item_spinner_dropdown)
                spinnerNoiseType.adapter = noiseTypeAdapter
                spinnerNoiseType.setSelection(stylableLayer.noiseType.coerceIn(0, com.astral.typer.utils.NoiseHelper.NOISE_TYPE_NAMES.lastIndex))
                spinnerNoiseType.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                        if (stylableLayer.noiseType != position) {
                            stylableLayer.noiseType = position
                            canvasView.invalidate()
                            showEffectMenu()
                        }
                    }
                    override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
                }
                settingsLayout.addView(spinnerNoiseType)

                // Noise Color
                val tvNoiseColor = TextView(this).apply { text = "Noise Color"; setTextColor(secondaryTextColor); setPadding(0, 16, 0, 8) }
                settingsLayout.addView(tvNoiseColor)
                val noiseColorScroll = createColorScroll(
                    stylableLayer.noiseColor,
                    { c -> stylableLayer.noiseColor = c; canvasView.invalidate(); showEffectMenu() },
                    { showColorWheelDialogForProperty(stylableLayer.noiseColor) { c -> stylableLayer.noiseColor = c; canvasView.invalidate(); showEffectMenu() } }
                )
                settingsLayout.addView(noiseColorScroll)

                // Randomize Seed Button
                val btnNoiseSeed = android.widget.Button(this).apply {
                    text = "Randomize Seed (${stylableLayer.noiseSeed})"
                    setTextColor(primaryTextColor)
                    background = GradientDrawable().apply {
                        setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                        setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                        cornerRadius = dpToPx(8).toFloat()
                    }
                    setOnClickListener {
                        val newSeed = java.util.Random().nextInt(20001) - 10000
                        stylableLayer.noiseSeed = newSeed
                        text = "Randomize Seed ($newSeed)"
                        canvasView.invalidate()
                    }
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        setMargins(0, dpToPx(12), 0, dpToPx(4))
                    }
                }
                settingsLayout.addView(btnNoiseSeed)

                // Frequency (0.001 to 0.500)
                val freqProgress = (stylableLayer.noiseFrequency * 1000f).toInt().coerceIn(1, 500)
                val sFreq = createSlider(String.format(java.util.Locale.US, "Frequency: %.3f", stylableLayer.noiseFrequency), freqProgress, 500) { }
                val tvFreq = sFreq.findViewWithTag<TextView>("SLIDER_LABEL")
                sFreq.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        val f = p.coerceAtLeast(1) / 1000f
                        stylableLayer.noiseFrequency = f
                        tvFreq?.text = String.format(java.util.Locale.US, "Frequency: %.3f", f)
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sFreq)

                // Opacity (0 to 100%)
                val opProgress = (stylableLayer.noiseOpacity * 100f).toInt().coerceIn(0, 100)
                val sOpacity = createSlider("Opacity: $opProgress%", opProgress, 100) { }
                val tvOpacity = sOpacity.findViewWithTag<TextView>("SLIDER_LABEL")
                sOpacity.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.noiseOpacity = p / 100f
                        tvOpacity?.text = "Opacity: $p%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sOpacity)

                // Transparency / Threshold (0 to 95%)
                val threshProgress = (stylableLayer.noiseThreshold * 100f).toInt().coerceIn(0, 95)
                val sThresh = createSlider("Transparency: $threshProgress%", threshProgress, 95) { }
                val tvThresh = sThresh.findViewWithTag<TextView>("SLIDER_LABEL")
                sThresh.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.noiseThreshold = p / 100f
                        tvThresh?.text = "Transparency: $p%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sThresh)

                // Density (0 to 100%) - controls spatial patch density variation
                val densProgress = (stylableLayer.noiseDensity * 100f).toInt().coerceIn(0, 100)
                val sDensity = createSlider("Density: $densProgress%", densProgress, 100) { }
                val tvDensity = sDensity.findViewWithTag<TextView>("SLIDER_LABEL")
                sDensity.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.noiseDensity = p / 100f
                        tvDensity?.text = "Density: $p%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sDensity)

                // Fractal Type Spinner
                val tvFractalType = TextView(this).apply { text = "Fractal Type"; setTextColor(primaryTextColor); setPadding(0, 16, 0, 8) }
                settingsLayout.addView(tvFractalType)
                val spinnerFractalType = android.widget.Spinner(this)
                val fractalTypeAdapter = android.widget.ArrayAdapter(this, R.layout.item_spinner, com.astral.typer.utils.NoiseHelper.FRACTAL_TYPE_NAMES)
                fractalTypeAdapter.setDropDownViewResource(R.layout.item_spinner_dropdown)
                spinnerFractalType.adapter = fractalTypeAdapter
                spinnerFractalType.setSelection(stylableLayer.noiseFractalType.coerceIn(0, com.astral.typer.utils.NoiseHelper.FRACTAL_TYPE_NAMES.lastIndex))
                spinnerFractalType.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                        if (stylableLayer.noiseFractalType != position) {
                            stylableLayer.noiseFractalType = position
                            if ((position == 4 || position == 5) && stylableLayer.noiseDomainWarpAmp == 0f) {
                                stylableLayer.noiseDomainWarpAmp = 30f
                            }
                            canvasView.invalidate()
                            showEffectMenu()
                        }
                    }
                    override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
                }
                settingsLayout.addView(spinnerFractalType)

                // Fractal sub-parameters (shown when fractalType != None)
                if (stylableLayer.noiseFractalType != 0) {
                    val octProgress = (stylableLayer.noiseFractalOctaves - 1).coerceIn(0, 4)
                    val sOct = createSlider("Octaves: ${stylableLayer.noiseFractalOctaves}", octProgress, 4) { }
                    val tvOct = sOct.findViewWithTag<TextView>("SLIDER_LABEL")
                    sOct.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                            val oct = p + 1
                            stylableLayer.noiseFractalOctaves = oct
                            tvOct?.text = "Octaves: $oct"
                            canvasView.invalidate()
                        }
                        override fun onStartTrackingTouch(s: SeekBar?) {}
                        override fun onStopTrackingTouch(s: SeekBar?) {}
                    })
                    settingsLayout.addView(sOct)

                    val lacProgress = (stylableLayer.noiseFractalLacunarity * 100f).toInt().coerceIn(10, 1000)
                    val sLac = createSlider(String.format(java.util.Locale.US, "Lacunarity: %.2f", stylableLayer.noiseFractalLacunarity), lacProgress, 1000) { }
                    val tvLac = sLac.findViewWithTag<TextView>("SLIDER_LABEL")
                    sLac.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                            val lac = p.coerceAtLeast(10) / 100f
                            stylableLayer.noiseFractalLacunarity = lac
                            tvLac?.text = String.format(java.util.Locale.US, "Lacunarity: %.2f", lac)
                            canvasView.invalidate()
                        }
                        override fun onStartTrackingTouch(s: SeekBar?) {}
                        override fun onStopTrackingTouch(s: SeekBar?) {}
                    })
                    settingsLayout.addView(sLac)

                    val gainProgress = (stylableLayer.noiseFractalGain * 100f).toInt().coerceIn(0, 200)
                    val sGain = createSlider(String.format(java.util.Locale.US, "Gain: %.2f", stylableLayer.noiseFractalGain), gainProgress, 200) { }
                    val tvGain = sGain.findViewWithTag<TextView>("SLIDER_LABEL")
                    sGain.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                            val g = p / 100f
                            stylableLayer.noiseFractalGain = g
                            tvGain?.text = String.format(java.util.Locale.US, "Gain: %.2f", g)
                            canvasView.invalidate()
                        }
                        override fun onStartTrackingTouch(s: SeekBar?) {}
                        override fun onStopTrackingTouch(s: SeekBar?) {}
                    })
                    settingsLayout.addView(sGain)

                    val wsProgress = ((stylableLayer.noiseFractalWeightedStrength + 2f) * 100f).toInt().coerceIn(0, 400)
                    val sWs = createSlider(String.format(java.util.Locale.US, "Weighted Strength: %.2f", stylableLayer.noiseFractalWeightedStrength), wsProgress, 400) { }
                    val tvWs = sWs.findViewWithTag<TextView>("SLIDER_LABEL")
                    sWs.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                            val ws = (p - 200) / 100f
                            stylableLayer.noiseFractalWeightedStrength = ws
                            tvWs?.text = String.format(java.util.Locale.US, "Weighted Strength: %.2f", ws)
                            canvasView.invalidate()
                        }
                        override fun onStartTrackingTouch(s: SeekBar?) {}
                        override fun onStopTrackingTouch(s: SeekBar?) {}
                    })
                    settingsLayout.addView(sWs)

                    if (stylableLayer.noiseFractalType == 3) {
                        val ppProgress = (stylableLayer.noiseFractalPingPongStrength * 100f).toInt().coerceIn(0, 1000)
                        val sPp = createSlider(String.format(java.util.Locale.US, "Ping Pong Strength: %.2f", stylableLayer.noiseFractalPingPongStrength), ppProgress, 1000) { }
                        val tvPp = sPp.findViewWithTag<TextView>("SLIDER_LABEL")
                        sPp.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                            override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                                val pp = p / 100f
                                stylableLayer.noiseFractalPingPongStrength = pp
                                tvPp?.text = String.format(java.util.Locale.US, "Ping Pong Strength: %.2f", pp)
                                canvasView.invalidate()
                            }
                            override fun onStartTrackingTouch(s: SeekBar?) {}
                            override fun onStopTrackingTouch(s: SeekBar?) {}
                        })
                        settingsLayout.addView(sPp)
                    }
                }

                // Cellular sub-parameters (shown when noiseType == Cellular)
                if (stylableLayer.noiseType == 2) {
                    val tvDistFn = TextView(this).apply { text = "Distance Function"; setTextColor(primaryTextColor); setPadding(0, 16, 0, 8) }
                    settingsLayout.addView(tvDistFn)
                    val spinnerDistFn = android.widget.Spinner(this)
                    val distAdapter = android.widget.ArrayAdapter(this, R.layout.item_spinner, com.astral.typer.utils.NoiseHelper.CELLULAR_DISTANCE_NAMES)
                    distAdapter.setDropDownViewResource(R.layout.item_spinner_dropdown)
                    spinnerDistFn.adapter = distAdapter
                    spinnerDistFn.setSelection(stylableLayer.noiseCellularDistanceFunction.coerceIn(0, com.astral.typer.utils.NoiseHelper.CELLULAR_DISTANCE_NAMES.lastIndex))
                    spinnerDistFn.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                        override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                            if (stylableLayer.noiseCellularDistanceFunction != position) {
                                stylableLayer.noiseCellularDistanceFunction = position
                                canvasView.invalidate()
                            }
                        }
                        override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
                    }
                    settingsLayout.addView(spinnerDistFn)

                    val tvRetType = TextView(this).apply { text = "Return Type"; setTextColor(primaryTextColor); setPadding(0, 16, 0, 8) }
                    settingsLayout.addView(tvRetType)
                    val spinnerRetType = android.widget.Spinner(this)
                    val retAdapter = android.widget.ArrayAdapter(this, R.layout.item_spinner, com.astral.typer.utils.NoiseHelper.CELLULAR_RETURN_NAMES)
                    retAdapter.setDropDownViewResource(R.layout.item_spinner_dropdown)
                    spinnerRetType.adapter = retAdapter
                    spinnerRetType.setSelection(stylableLayer.noiseCellularReturnType.coerceIn(0, com.astral.typer.utils.NoiseHelper.CELLULAR_RETURN_NAMES.lastIndex))
                    spinnerRetType.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                        override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                            if (stylableLayer.noiseCellularReturnType != position) {
                                stylableLayer.noiseCellularReturnType = position
                                canvasView.invalidate()
                            }
                        }
                        override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
                    }
                    settingsLayout.addView(spinnerRetType)

                    val jitProgress = (stylableLayer.noiseCellularJitter * 100f).toInt().coerceIn(0, 200)
                    val sJit = createSlider(String.format(java.util.Locale.US, "Jitter: %.2f", stylableLayer.noiseCellularJitter), jitProgress, 200) { }
                    val tvJit = sJit.findViewWithTag<TextView>("SLIDER_LABEL")
                    sJit.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                            val j = p / 100f
                            stylableLayer.noiseCellularJitter = j
                            tvJit?.text = String.format(java.util.Locale.US, "Jitter: %.2f", j)
                            canvasView.invalidate()
                        }
                        override fun onStartTrackingTouch(s: SeekBar?) {}
                        override fun onStopTrackingTouch(s: SeekBar?) {}
                    })
                    settingsLayout.addView(sJit)
                }

                // Domain Warp Type Spinner
                val tvWarpType = TextView(this).apply { text = "Domain Warp"; setTextColor(primaryTextColor); setPadding(0, 16, 0, 8) }
                settingsLayout.addView(tvWarpType)
                val spinnerWarpType = android.widget.Spinner(this)
                val warpAdapter = android.widget.ArrayAdapter(this, R.layout.item_spinner, com.astral.typer.utils.NoiseHelper.DOMAIN_WARP_TYPE_NAMES)
                warpAdapter.setDropDownViewResource(R.layout.item_spinner_dropdown)
                spinnerWarpType.adapter = warpAdapter
                spinnerWarpType.setSelection(stylableLayer.noiseDomainWarpType.coerceIn(0, com.astral.typer.utils.NoiseHelper.DOMAIN_WARP_TYPE_NAMES.lastIndex))
                spinnerWarpType.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                        if (stylableLayer.noiseDomainWarpType != position) {
                            stylableLayer.noiseDomainWarpType = position
                            canvasView.invalidate()
                        }
                    }
                    override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
                }
                settingsLayout.addView(spinnerWarpType)

                // Domain Warp Amplitude (0 to 200)
                val ampProgress = stylableLayer.noiseDomainWarpAmp.toInt().coerceIn(0, 200)
                val sAmp = createSlider("Warp Amplitude: $ampProgress", ampProgress, 200) { }
                val tvAmp = sAmp.findViewWithTag<TextView>("SLIDER_LABEL")
                sAmp.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.noiseDomainWarpAmp = p.toFloat()
                        tvAmp?.text = "Warp Amplitude: $p"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sAmp)
        }

        if (isEffectActive(TextEffectType.TEXT_TAIL)) {
                // Slider: Tail Length (0 to 200)
                val currentLength = stylableLayer.tailLength
                val s1 = createSlider("Tail Length: ${currentLength.toInt()}", currentLength.toInt(), 200) { }
                val tv1 = s1.findViewWithTag<TextView>("SLIDER_LABEL")
                s1.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.tailLength = p.toFloat()
                        tv1?.text = "Tail Length: $p"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {
                        canvasView.isSliderInteracting = true
                    }
                    override fun onStopTrackingTouch(s: SeekBar?) {
                        canvasView.isSliderInteracting = false
                        canvasView.invalidate()
                    }
                })
                settingsLayout.addView(s1)

                // Slider: Tail Wavy Intensity (0 to 50)
                val currentWavy = stylableLayer.tailWavyIntensity
                val s2 = createSlider("Tail Wavy Intensity: ${currentWavy.toInt()}", currentWavy.toInt(), 50) { }
                val tv2 = s2.findViewWithTag<TextView>("SLIDER_LABEL")
                s2.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.tailWavyIntensity = p.toFloat()
                        tv2?.text = "Tail Wavy Intensity: $p"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {
                        canvasView.isSliderInteracting = true
                    }
                    override fun onStopTrackingTouch(s: SeekBar?) {
                        canvasView.isSliderInteracting = false
                        canvasView.invalidate()
                    }
                })
                settingsLayout.addView(s2)

                // Slider: Angle (0 to 360)
                val currentAngle = stylableLayer.tailAngle
                val s3 = createSlider("Angle: ${currentAngle.toInt()}°", currentAngle.toInt(), 360) { }
                val tv3 = s3.findViewWithTag<TextView>("SLIDER_LABEL")
                s3.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.tailAngle = p.toFloat()
                        tv3?.text = "Angle: $p°"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {
                        canvasView.isSliderInteracting = true
                    }
                    override fun onStopTrackingTouch(s: SeekBar?) {
                        canvasView.isSliderInteracting = false
                        canvasView.invalidate()
                    }
                })
                settingsLayout.addView(s3)

                // Slider: Offset X (-200 to 200)
                val currentOffsetX = stylableLayer.tailOffsetX
                var sOffsetX: View? = null
                sOffsetX = createSlider("Offset X: ${currentOffsetX.toInt()}", (currentOffsetX + 200).toInt(), 400) { p ->
                    val offsetVal = p - 200
                    stylableLayer.tailOffsetX = offsetVal.toFloat()
                    sOffsetX?.findViewWithTag<TextView>("SLIDER_LABEL")?.text = "Offset X: $offsetVal"
                    canvasView.invalidate()
                }
                settingsLayout.addView(sOffsetX)

                // Slider: Offset Y (-200 to 200)
                val currentOffsetY = stylableLayer.tailOffsetY
                var sOffsetY: View? = null
                sOffsetY = createSlider("Offset Y: ${currentOffsetY.toInt()}", (currentOffsetY + 200).toInt(), 400) { p ->
                    val offsetVal = p - 200
                    stylableLayer.tailOffsetY = offsetVal.toFloat()
                    sOffsetY?.findViewWithTag<TextView>("SLIDER_LABEL")?.text = "Offset Y: $offsetVal"
                    canvasView.invalidate()
                }
                settingsLayout.addView(sOffsetY)

                // Slider: Thickness (1 to 100)
                val currentThickness = stylableLayer.tailThickness
                var sThickness: View? = null
                sThickness = createSlider("Thickness: ${currentThickness.toInt()}", currentThickness.toInt(), 100) { p ->
                    val thickVal = p.coerceAtLeast(1)
                    stylableLayer.tailThickness = thickVal.toFloat()
                    sThickness?.findViewWithTag<TextView>("SLIDER_LABEL")?.text = "Thickness: $thickVal"
                    canvasView.invalidate()
                }
                settingsLayout.addView(sThickness)

                // Checkbox: Arrow Point
                val cbArrow = android.widget.CheckBox(this).apply {
                    text = "Arrow Point"
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                    isChecked = stylableLayer.tailArrowPoint
                    setOnCheckedChangeListener { _, isChecked ->
                        stylableLayer.tailArrowPoint = isChecked
                        canvasView.invalidate()
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply {
                        setMargins(0, dpToPx(12), 0, 0)
                    }
                }
                settingsLayout.addView(cbArrow)

                // Button: Randomize Seed
                val btnRandomSeed = android.widget.Button(this).apply {
                    text = "Randomize Seed"
                    background = GradientDrawable().apply { setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor)); setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor)); cornerRadius = dpToPx(8).toFloat() }
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                    setOnClickListener {
                        stylableLayer.tailSeed = System.currentTimeMillis()
                        canvasView.invalidate()
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply {
                        setMargins(0, dpToPx(16), 0, 0)
                    }
                }
                settingsLayout.addView(btnRandomSeed)
        }

        mainLayout.addView(settingsLayout)
    }

    private fun showTextureMenu() {
        val container = prepareContainer()
        val layer = canvasView.getSelectedLayer() ?: return
        val stylableLayer = layer as? StylableLayer ?: return

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setPadding(dpToPx(16), dpToPx(8), dpToPx(16), dpToPx(8))
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = 2f
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        // Import Button
        val btnImport = android.widget.Button(this).apply {
            text = "Import"
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            background = GradientDrawable().apply {
                setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                    setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                    cornerRadius = dpToPx(8).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(0, 0, dpToPx(8), 0)
            }
            setOnClickListener {
                importTextureLauncher.launch("image/*")
            }
        }
        btnRow.addView(btnImport)

        // Browse Button
        val btnBrowse = android.widget.Button(this).apply {
            text = "Browse"
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            background = GradientDrawable().apply {
                setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                    setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                    cornerRadius = dpToPx(8).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(dpToPx(8), 0, 0, 0)
            }
            setOnClickListener {
                showPatternBrowser()
            }
        }
        btnRow.addView(btnBrowse)
        layout.addView(btnRow)

        if (stylableLayer.textureBitmap != null || stylableLayer.patternName != null) {
            val settingsScroll = ScrollView(this).apply {
                isVerticalScrollBarEnabled = false
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            }
            val settingsLayout = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 16, 0, 0)
            }
            settingsScroll.addView(settingsLayout)

            if (stylableLayer.patternName != null) {
                val patternName = stylableLayer.patternName!!
                val isT8rin = com.astral.typer.utils.PatternManager.isT8rinPattern(patternName)
                val currentPatternScale = stylableLayer.patternScale
                val currentPatternAlpha = stylableLayer.patternAlpha
                val currentPatternRotation = stylableLayer.patternRotation

                if (!isT8rin) {
                    // Color (SVG patterns only)
                    settingsLayout.addView(TextView(this).apply { text = "Pattern Color"; setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary)) })
                    settingsLayout.addView(createColorScroll(stylableLayer.patternColor,
                        { c -> stylableLayer.patternColor = c; canvasView.invalidate(); showTextureMenu() },
                        { showColorWheelDialogForProperty(stylableLayer.patternColor) { c -> stylableLayer.patternColor = c; canvasView.invalidate(); showTextureMenu() } }
                    ))

                    // Intensity (SVG patterns only)
                    val initialIntensity = ((5.0f - currentPatternScale) / 4.9f * 100).toInt().coerceIn(0, 100)
                    val sIntensity = createSlider("Intensity: $initialIntensity%", initialIntensity, 100) {
                        val scale = 5.0f - (it / 100f * 4.9f)
                        stylableLayer.patternScale = scale
                        canvasView.invalidate()
                    }
                    val tvIntensity = sIntensity.findViewWithTag<TextView>("SLIDER_LABEL")
                    sIntensity.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                            val scale = 5.0f - (p / 100f * 4.9f)
                            stylableLayer.patternScale = scale
                            tvIntensity?.text = "Intensity: $p%"
                            canvasView.invalidate()
                        }
                        override fun onStartTrackingTouch(s: SeekBar?) {}
                        override fun onStopTrackingTouch(s: SeekBar?) {}
                    })
                    settingsLayout.addView(sIntensity)
                }

                // Opacity
                val sOpacity = createSlider("Opacity: ${(currentPatternAlpha / 2.55f).toInt()}%", currentPatternAlpha, 255) {
                    stylableLayer.patternAlpha = it
                    canvasView.invalidate()
                }
                val tvOpacity = sOpacity.findViewWithTag<TextView>("SLIDER_LABEL")
                sOpacity.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.patternAlpha = p
                        tvOpacity?.text = "Opacity: ${(p / 2.55f).toInt()}%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sOpacity)

                // Rotation
                val sRotation = createSlider("Rotation: ${currentPatternRotation.toInt()}°", currentPatternRotation.toInt(), 360) {
                    stylableLayer.patternRotation = it.toFloat()
                    canvasView.invalidate()
                }
                val tvRotation = sRotation.findViewWithTag<TextView>("SLIDER_LABEL")
                sRotation.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        stylableLayer.patternRotation = p.toFloat()
                        tvRotation?.text = "Rotation: $p°"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                settingsLayout.addView(sRotation)

                if (isT8rin) {
                    var currentConfig = com.astral.typer.utils.textures.T8rinTextureConfig.fromJson(stylableLayer.patternParams, patternName)

                    fun applyT8rinConfig(newConfig: com.astral.typer.utils.textures.T8rinTextureConfig) {
                        currentConfig = newConfig
                        stylableLayer.patternParams = com.astral.typer.utils.textures.T8rinTextureConfig.toJson(newConfig)
                        canvasView.invalidate()
                    }

                    fun addFloatParam(
                        title: String,
                        initial: Float,
                        minVal: Float,
                        maxVal: Float,
                        integer: Boolean = false,
                        onUpdate: (Float) -> Unit
                    ) {
                        val span = (maxVal - minVal).coerceAtLeast(0.0001f)
                        val steps = if (integer) span.toInt().coerceAtLeast(1) else 1000
                        val clamped = initial.coerceIn(minVal, maxVal)
                        val initProgress = if (integer) {
                            (clamped - minVal).toInt().coerceIn(0, steps)
                        } else {
                            (((clamped - minVal) / span) * steps).toInt().coerceIn(0, steps)
                        }
                        fun formatVal(v: Float): String = if (integer) {
                            v.toInt().toString()
                        } else if (span <= 0.25f) {
                            String.format(java.util.Locale.US, "%.3f", v)
                        } else {
                            String.format(java.util.Locale.US, "%.2f", v)
                        }
                        val slider = createSlider("$title: ${formatVal(clamped)}", initProgress, steps) { p ->
                            val v = if (integer) minVal + p else minVal + (p.toFloat() / steps) * span
                            onUpdate(v)
                        }
                        val tvLabel = slider.findViewWithTag<TextView>("SLIDER_LABEL")
                        slider.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                                val v = if (integer) minVal + p else minVal + (p.toFloat() / steps) * span
                                tvLabel?.text = "$title: ${formatVal(v)}"
                                if (fromUser) onUpdate(v)
                            }
                            override fun onStartTrackingTouch(s: SeekBar?) {}
                            override fun onStopTrackingTouch(s: SeekBar?) {}
                        })
                        settingsLayout.addView(slider)
                    }

                    val t8rinPattern = com.astral.typer.utils.PatternManager.findT8rinPatternType(patternName)
                    val t8rinRaymarch = com.astral.typer.utils.PatternManager.findT8rinRaymarchType(patternName)

                    if (t8rinPattern != null) {
                        val resolvedValues = t8rinPattern.resolve(currentConfig.values)
                        val baseColors = if (currentConfig.colors.isNotEmpty()) currentConfig.colors else t8rinPattern.defaultColors

                        repeat(t8rinPattern.colorCount) { idx ->
                            val curColor = baseColors.getOrElse(idx) { t8rinPattern.defaultColors.getOrElse(idx) { Color.WHITE } }
                            settingsLayout.addView(TextView(this).apply {
                                text = "Color ${idx + 1}"
                                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary))
                                setPadding(0, 8, 0, 2)
                            })
                            settingsLayout.addView(createColorScroll(curColor,
                                { c ->
                                    val updatedColors = List(4) { i ->
                                        if (i == idx) c else currentConfig.colors.getOrElse(i) { t8rinPattern.defaultColors.getOrElse(i) { Color.WHITE } }
                                    }
                                    applyT8rinConfig(currentConfig.copy(colors = updatedColors))
                                    showTextureMenu()
                                },
                                {
                                    showColorWheelDialogForProperty(curColor) { c ->
                                        val updatedColors = List(4) { i ->
                                            if (i == idx) c else currentConfig.colors.getOrElse(i) { t8rinPattern.defaultColors.getOrElse(i) { Color.WHITE } }
                                        }
                                        applyT8rinConfig(currentConfig.copy(colors = updatedColors))
                                        showTextureMenu()
                                    }
                                }
                            ))
                        }

                        t8rinPattern.parameters.forEach { param ->
                            val curVal = resolvedValues[param.name] ?: param.defaultValue
                            addFloatParam(
                                title = param.title,
                                initial = curVal,
                                minVal = param.range.start,
                                maxVal = param.range.endInclusive,
                                integer = param.integer
                            ) { newVal ->
                                applyT8rinConfig(currentConfig.copy(values = currentConfig.values + (param.name to newVal)))
                            }
                        }

                        if (t8rinPattern.placement == com.astral.typer.utils.textures.T8rinPatternPlacement.Canvas) {
                            addFloatParam("Frequency", currentConfig.frequency, 0.1f, 64f) { v ->
                                applyT8rinConfig(currentConfig.copy(frequency = v))
                            }
                            addFloatParam("Offset X", currentConfig.offsetX, -1f, 1f) { v ->
                                applyT8rinConfig(currentConfig.copy(offsetX = v))
                            }
                            addFloatParam("Offset Y", currentConfig.offsetY, -1f, 1f) { v ->
                                applyT8rinConfig(currentConfig.copy(offsetY = v))
                            }
                        } else if (t8rinPattern.hasScale) {
                            val currentScale = (t8rinPattern.defaultFrequency / t8rinPattern.resolveFrequency(currentConfig.frequency)).coerceIn(0.25f, 4f)
                            addFloatParam("Scale", currentScale, 0.25f, 4f) { v ->
                                applyT8rinConfig(currentConfig.copy(frequency = t8rinPattern.defaultFrequency / v))
                            }
                        }

                        if (t8rinPattern.hasRotation) {
                            addFloatParam("Shader Rotation", currentConfig.shaderRotation, -180f, 180f) { v ->
                                applyT8rinConfig(currentConfig.copy(shaderRotation = v))
                            }
                        }

                        if (t8rinPattern.placement == com.astral.typer.utils.textures.T8rinPatternPlacement.Phase) {
                            addFloatParam("Phase", currentConfig.phaseX, 0f, 1f) { v ->
                                applyT8rinConfig(currentConfig.copy(phaseX = v))
                            }
                        } else if (t8rinPattern.placement == com.astral.typer.utils.textures.T8rinPatternPlacement.PhaseXY) {
                            addFloatParam("Phase X", currentConfig.phaseX, 0f, 1f) { v ->
                                applyT8rinConfig(currentConfig.copy(phaseX = v))
                            }
                            addFloatParam("Phase Y", currentConfig.phaseY, 0f, 1f) { v ->
                                applyT8rinConfig(currentConfig.copy(phaseY = v))
                            }
                        }
                    } else if (t8rinRaymarch != null) {
                        settingsLayout.addView(TextView(this).apply {
                            text = "Object Color"
                            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary))
                            setPadding(0, 8, 0, 2)
                        })
                        settingsLayout.addView(createColorScroll(currentConfig.objectColor,
                            { c -> applyT8rinConfig(currentConfig.copy(objectColor = c)); showTextureMenu() },
                            { showColorWheelDialogForProperty(currentConfig.objectColor) { c -> applyT8rinConfig(currentConfig.copy(objectColor = c)); showTextureMenu() } }
                        ))

                        settingsLayout.addView(TextView(this).apply {
                            text = "Background Color"
                            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary))
                            setPadding(0, 8, 0, 2)
                        })
                        settingsLayout.addView(createColorScroll(currentConfig.backgroundColor,
                            { c -> applyT8rinConfig(currentConfig.copy(backgroundColor = c)); showTextureMenu() },
                            { showColorWheelDialogForProperty(currentConfig.backgroundColor) { c -> applyT8rinConfig(currentConfig.copy(backgroundColor = c)); showTextureMenu() } }
                        ))

                        if (t8rinRaymarch.hasInnerRadius) {
                            addFloatParam("Inner Radius", currentConfig.innerRadius, 0.5f, 1.2f) { v ->
                                applyT8rinConfig(currentConfig.copy(innerRadius = v))
                            }
                        }
                        addFloatParam("Object Size", currentConfig.objectSize, 0.25f, 2.5f) { v ->
                            applyT8rinConfig(currentConfig.copy(objectSize = v))
                        }
                        if (t8rinRaymarch.hasThickness) {
                            addFloatParam("Thickness", currentConfig.thickness, 0.03f, 0.4f) { v ->
                                applyT8rinConfig(currentConfig.copy(thickness = v))
                            }
                        }
                        if (t8rinRaymarch.hasRoundness) {
                            addFloatParam("Roundness", currentConfig.roundness, 0f, 0.2f) { v ->
                                applyT8rinConfig(currentConfig.copy(roundness = v))
                            }
                        }
                        if (t8rinRaymarch.hasRotation) {
                            addFloatParam("Rotation X", currentConfig.rotationX, -180f, 180f) { v ->
                                applyT8rinConfig(currentConfig.copy(rotationX = v))
                            }
                            addFloatParam("Rotation Y", currentConfig.rotationY, -180f, 180f) { v ->
                                applyT8rinConfig(currentConfig.copy(rotationY = v))
                            }
                            addFloatParam("Rotation Z", currentConfig.rotationZ, -180f, 180f) { v ->
                                applyT8rinConfig(currentConfig.copy(rotationZ = v))
                            }
                        }
                        addFloatParam("Camera Distance", currentConfig.cameraDistance, 1.5f, 8f) { v ->
                            applyT8rinConfig(currentConfig.copy(cameraDistance = v))
                        }
                        addFloatParam("Camera Yaw", currentConfig.cameraYaw, -180f, 180f) { v ->
                            applyT8rinConfig(currentConfig.copy(cameraYaw = v))
                        }
                        addFloatParam("Camera Pitch", currentConfig.cameraPitch, -80f, 80f) { v ->
                            applyT8rinConfig(currentConfig.copy(cameraPitch = v))
                        }
                        addFloatParam("Field of View", currentConfig.fieldOfView, 20f, 90f) { v ->
                            applyT8rinConfig(currentConfig.copy(fieldOfView = v))
                        }
                        addFloatParam("Metallic", currentConfig.metallic, 0f, 1f) { v ->
                            applyT8rinConfig(currentConfig.copy(metallic = v))
                        }
                        addFloatParam("Roughness", currentConfig.roughness, 0.03f, 1f) { v ->
                            applyT8rinConfig(currentConfig.copy(roughness = v))
                        }
                        addFloatParam("Transmission", currentConfig.transmission, 0f, 1f) { v ->
                            applyT8rinConfig(currentConfig.copy(transmission = v))
                        }
                        addFloatParam("Light Angle", currentConfig.lightAngle, -180f, 180f) { v ->
                            applyT8rinConfig(currentConfig.copy(lightAngle = v))
                        }
                        addFloatParam("Light Elevation", currentConfig.lightElevation, -80f, 80f) { v ->
                            applyT8rinConfig(currentConfig.copy(lightElevation = v))
                        }
                        if (t8rinRaymarch.hasCount) {
                            addFloatParam("Count", currentConfig.count.toFloat(), 1f, 12f, integer = true) { v ->
                                applyT8rinConfig(currentConfig.copy(count = v.toInt()))
                            }
                        }
                    }

                    val btnResetParams = android.widget.Button(this).apply {
                        text = "Reset Params"
                        setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                        background = GradientDrawable().apply {
                            setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                            setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                            cornerRadius = dpToPx(8).toFloat()
                        }
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            setMargins(0, dpToPx(8), 0, dpToPx(6))
                        }
                        setOnClickListener {
                            applyT8rinConfig(com.astral.typer.utils.textures.T8rinTextureConfig.defaultForId(patternName))
                            showTextureMenu()
                        }
                    }
                    settingsLayout.addView(btnResetParams)
                }

                val btnClear = android.widget.Button(this).apply {
                    text = "Clear Pattern"
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                    background = GradientDrawable().apply { setColor(Color.parseColor("#880000")); cornerRadius = dpToPx(8).toFloat() }
                    setOnClickListener {
                        stylableLayer.patternName = null
                        stylableLayer.patternParams = null
                        canvasView.invalidate()
                        showTextureMenu()
                    }
                }
                settingsLayout.addView(btnClear)
            }

            // Offset Controls (Arrows)
            val controlsLabel = TextView(this).apply {
                text = if (stylableLayer.patternName != null) "Shift Pattern" else "Shift Texture"
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary))
                setPadding(0, 16, 0, 8)
            }
            settingsLayout.addView(controlsLabel)

            val controls = GridLayout(this).apply {
                columnCount = 3
                rowCount = 3
                alignmentMode = GridLayout.ALIGN_BOUNDS
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                }
            }

            fun createArrow(text: String, dx: Float, dy: Float): View {
                return android.widget.Button(this).apply {
                    this.text = text
                    textSize = 12f
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                    background = GradientDrawable().apply {
                         setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor)); setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                         cornerRadius = dpToPx(8).toFloat()
                    }
                    layoutParams = GridLayout.LayoutParams().apply {
                        width = dpToPx(40)
                        height = dpToPx(40)
                        setMargins(2,2,2,2)
                    }
                    setOnClickListener {
                        stylableLayer.textureOffsetX += dx
                        stylableLayer.textureOffsetY += dy
                        canvasView.invalidate()
                    }
                }
            }

            // Grid Layout for Arrows
            controls.addView(View(this), GridLayout.LayoutParams().apply { width = dpToPx(30); height = dpToPx(30) })
            controls.addView(createArrow("▲", 0f, -10f))
            controls.addView(View(this), GridLayout.LayoutParams().apply { width = dpToPx(30); height = dpToPx(30) })

            controls.addView(createArrow("◄", -10f, 0f))
            val btnReset = android.widget.Button(this).apply {
                text = "R"
                background = GradientDrawable().apply { setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor)); setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor)); cornerRadius = dpToPx(8).toFloat() }
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                layoutParams = GridLayout.LayoutParams().apply { width = dpToPx(40); height = dpToPx(40); setMargins(2,2,2,2) }
                setOnClickListener {
                    stylableLayer.textureOffsetX = 0f
                    stylableLayer.textureOffsetY = 0f
                    canvasView.invalidate()
                }
            }
            controls.addView(btnReset)
            controls.addView(createArrow("►", 10f, 0f))

            controls.addView(View(this), GridLayout.LayoutParams().apply { width = dpToPx(30); height = dpToPx(30) })
            controls.addView(createArrow("▼", 0f, 10f))
            controls.addView(View(this), GridLayout.LayoutParams().apply { width = dpToPx(30); height = dpToPx(30) })

            settingsLayout.addView(controls)
            layout.addView(settingsScroll)
        }

        container.addView(layout)
    }

    private fun showPatternBrowser() {
        val container = prepareContainer()
        val layer = canvasView.getSelectedLayer() ?: return
        val stylableLayer = layer as? StylableLayer ?: return

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        val titleBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(16, 8, 16, 8)
        }
        val btnBack = android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ic_close)
            setColorFilter(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appIconTint))
            setOnClickListener { showTextureMenu() }
        }
        val tvTitle = TextView(this).apply {
            text = "Browse Patterns"
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            textSize = 16f
            setPadding(16, 0, 0, 0)
        }
        titleBar.addView(btnBack)
        titleBar.addView(tvTitle)
        layout.addView(titleBar)

        val recyclerView = androidx.recyclerview.widget.RecyclerView(this).apply {
            layoutManager = androidx.recyclerview.widget.GridLayoutManager(this@EditorActivity, 4)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            setItemViewCacheSize(16)
        }

        val patterns = com.astral.typer.utils.PatternManager.listPatterns(this)
        val currentPatternName = stylableLayer.patternName
        recyclerView.adapter = PatternAdapter(lifecycleScope, patterns, currentPatternName) { selected ->
            stylableLayer.patternName = selected
            if (com.astral.typer.utils.PatternManager.isT8rinPattern(selected)) {
                stylableLayer.patternParams = com.astral.typer.utils.textures.T8rinTextureConfig.toJson(
                    com.astral.typer.utils.textures.T8rinTextureConfig.defaultForId(selected)
                )
                stylableLayer.patternScale = 1.0f
            } else {
                stylableLayer.patternParams = null
                if (stylableLayer.patternScale == 0f) stylableLayer.patternScale = 1.0f
            }
            if (stylableLayer.patternAlpha == 0) stylableLayer.patternAlpha = 255
            canvasView.invalidate()
            showTextureMenu()
        }
        layout.addView(recyclerView)

        container.addView(layout)
    }

    private fun enterCutMode() {
        if (btnApplyCut != null) return
        canvasView.enterCutMode()

        // Hide standard menus
        binding.bottomMenuContainer.visibility = View.GONE
        hidePropertyDetail()

        // Show Apply/Cancel
        val btn = android.widget.Button(this).apply {
            text = "APPLY CUT"
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            background = GradientDrawable().apply {
                setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor)); setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                cornerRadius = dpToPx(20).toFloat()
                setStroke(dpToPx(2), Color.WHITE)
            }
            layoutParams = FrameLayout.LayoutParams(
                dpToPx(140),
                dpToPx(48)
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                setMargins(0, 0, 0, dpToPx(32))
            }
            setOnClickListener {
                canvasView.applyCut()
                exitCutModeUI()
            }
        }
        binding.canvasContainer.addView(btn)
        btnApplyCut = btn

        // Add Cancel button top-right? Or reuse back button logic?
        // Let's add a simple X button on screen or rely on top bar?
        // Top bar is still visible. But we might want to prevent other actions.
        // Let's assume user presses Apply or Back.
        // We should handle Back press to cancel cut mode if active.
    }

    private fun exitCutModeUI() {
        btnApplyCut?.let {
            binding.canvasContainer.removeView(it)
            btnApplyCut = null
        }
        canvasView.exitCutMode()
        binding.bottomMenuContainer.visibility = View.VISIBLE
        showPropertiesMenu()
    }

    // ==================== RESIZE CANVAS ====================

    private fun showResizeCanvasDialog() {
        binding.saveSidebar.root.visibility = View.GONE

        val currentW = canvasView.canvasWidth.coerceAtLeast(1)
        val currentH = canvasView.canvasHeight.coerceAtLeast(1)
        val aspectRatio = currentW.toDouble() / currentH.toDouble()

        val dialogView = layoutInflater.inflate(R.layout.dialog_resize_canvas, null)
        val tvCurrentSize = dialogView.findViewById<TextView>(R.id.tvResizeCurrentSize)
        val etWidth = dialogView.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.etResizeWidth)
        val etHeight = dialogView.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.etResizeHeight)
        val cbKeepRatio = dialogView.findViewById<android.widget.CheckBox>(R.id.cbKeepRatio)
        val btnCancel = dialogView.findViewById<android.widget.Button>(R.id.btnResizeCancel)
        val btnApply = dialogView.findViewById<android.widget.Button>(R.id.btnResizeApply)

        tvCurrentSize.text = "Current: $currentW × $currentH px"
        etWidth.setText(currentW.toString())
        etHeight.setText(currentH.toString())
        cbKeepRatio.isChecked = true

        var isSyncing = false

        etWidth.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                if (isSyncing || !cbKeepRatio.isChecked) return
                val w = s?.toString()?.toIntOrNull() ?: return
                if (w > 0) {
                    isSyncing = true
                    val syncedH = kotlin.math.round(w / aspectRatio).toInt().coerceAtLeast(1)
                    etHeight.setText(syncedH.toString())
                    etHeight.setSelection(etHeight.text?.length ?: 0)
                    isSyncing = false
                }
            }
        })

        etHeight.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                if (isSyncing || !cbKeepRatio.isChecked) return
                val h = s?.toString()?.toIntOrNull() ?: return
                if (h > 0) {
                    isSyncing = true
                    val syncedW = kotlin.math.round(h * aspectRatio).toInt().coerceAtLeast(1)
                    etWidth.setText(syncedW.toString())
                    etWidth.setSelection(etWidth.text?.length ?: 0)
                    isSyncing = false
                }
            }
        })

        cbKeepRatio.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                val w = etWidth.text?.toString()?.toIntOrNull()
                if (w != null && w > 0) {
                    isSyncing = true
                    val syncedH = kotlin.math.round(w / aspectRatio).toInt().coerceAtLeast(1)
                    etHeight.setText(syncedH.toString())
                    isSyncing = false
                }
            }
        }

        val dialog = android.app.AlertDialog.Builder(this)
            .setView(dialogView)
            .create()
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))

        btnCancel.setOnClickListener { dialog.dismiss() }
        btnApply.setOnClickListener {
            val newW = etWidth.text?.toString()?.toIntOrNull()
            val newH = etHeight.text?.toString()?.toIntOrNull()
            if (newW == null || newH == null || newW < 1 || newH < 1) {
                Toast.makeText(this, "Width dan Height harus lebih dari 0", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (newW == currentW && newH == currentH) {
                dialog.dismiss()
                return@setOnClickListener
            }
            dialog.dismiss()
            performResizeCanvas(newW, newH)
        }

        dialog.show()
    }

    private fun performResizeCanvas(newWidth: Int, newHeight: Int) {
        binding.loadingOverlay.visibility = View.VISIBLE
        lifecycleScope.launch(Dispatchers.Default) {
            try {
                val resizedTiles = canvasView.createResizedBackgroundTiles(newWidth, newHeight)
                withContext(Dispatchers.Main) {
                    canvasView.applyResizedCanvasTiles(resizedTiles, newWidth, newHeight)
                    Toast.makeText(this@EditorActivity, "Canvas resized to ${newWidth} × ${newHeight}", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@EditorActivity, "Resize failed: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
                }
            } finally {
                withContext(Dispatchers.Main) {
                    binding.loadingOverlay.visibility = View.GONE
                }
            }
        }
    }

    // ==================== CUT CANVAS MODE ====================

    private data class CutAspectPreset(
        val id: String,
        val portraitW: Float,
        val portraitH: Float,
        val portraitLabel: String,
        val landscapeLabel: String
    )

    private val cutAspectPresets = listOf(
        CutAspectPreset("1x1", 1f, 1f, "1×1", "1×1"),
        CutAspectPreset("1x2", 1f, 2f, "1×2", "2×1"),
        CutAspectPreset("2x3", 2f, 3f, "2×3", "3×2"),
        CutAspectPreset("3x4", 3f, 4f, "3×4", "4×3"),
        CutAspectPreset("4x5", 4f, 5f, "4×5", "5×4"),
        CutAspectPreset("5x7", 5f, 7f, "5×7", "7×5"),
        CutAspectPreset("8.5x11", 8.5f, 11f, "8,5×11", "11×8,5"),
        CutAspectPreset("9x16", 9f, 16f, "9×16", "16×9"),
        CutAspectPreset("10x16", 10f, 16f, "10×16", "16×10")
    )

    private var isCutCanvasHorizontal = false
    private var selectedCutAspectId: String? = null // null = free, "ORIGINAL" = original, or preset.id
    private var isCutCanvasControlsInitialized = false

    private fun enterCutCanvasMode() {
        binding.saveSidebar.root.visibility = View.GONE

        // Exit conflicting editor modes cleanly
        if (isInpaintMode) toggleInpaintMode()
        if (isTyperModeActive) toggleTyperMode()
        if (canvasView.isCutModeActive()) exitCutModeUI()
        hidePropertyDetail()

        isCutCanvasHorizontal = canvasView.canvasWidth > canvasView.canvasHeight
        selectedCutAspectId = null

        val controls = binding.cutCanvasControls
        if (!isCutCanvasControlsInitialized) {
            isCutCanvasControlsInitialized = true

            controls.degreeProtractor.onAngleChanged = { deg ->
                canvasView.setCutCanvasFineAngle(deg)
            }
            controls.degreeProtractor.onInteractionStateChanged = { interacting ->
                canvasView.setCutCanvasInteracting(interacting)
            }

            controls.btnCutAspect.setOnClickListener {
                showCutCanvasAspectPanel()
            }
            controls.btnCutRotate.setOnClickListener {
                canvasView.rotateCutCanvas90()
                updateCutCanvasToolHighlights()
            }
            controls.btnCutMirrorH.setOnClickListener {
                canvasView.toggleCutCanvasMirrorH()
                updateCutCanvasToolHighlights()
            }
            controls.btnCutMirrorV.setOnClickListener {
                canvasView.toggleCutCanvasMirrorV()
                updateCutCanvasToolHighlights()
            }
            controls.btnCutCancel.setOnClickListener {
                exitCutCanvasMode()
            }
            controls.btnCutApply.setOnClickListener {
                applyCutCanvas()
            }

            controls.btnCutOrientVertical.setOnClickListener {
                if (isCutCanvasHorizontal) {
                    isCutCanvasHorizontal = false
                    onCutCanvasOrientationChanged()
                }
            }
            controls.btnCutOrientHorizontal.setOnClickListener {
                if (!isCutCanvasHorizontal) {
                    isCutCanvasHorizontal = true
                    onCutCanvasOrientationChanged()
                }
            }
            controls.btnCutAspectDone.setOnClickListener {
                hideCutCanvasAspectPanel()
            }
        }

        canvasView.onCutCanvasBoundsChanged = { w, h ->
            controls.tvCutDimensions.text = "$w × $h"
        }
        canvasView.onCutCanvasAngleSynced = { deg ->
            controls.degreeProtractor.setAngle(deg, notify = false)
        }

        controls.degreeProtractor.setAngle(0f, notify = false)

        // Hide normal bottom menus and show Cut Canvas controls inside bottomMenuContainer
        binding.bottomMenuContainer.visibility = View.VISIBLE
        binding.menuInsert.visibility = View.GONE
        binding.menuProperties.visibility = View.GONE
        controls.cutCanvasRoot.visibility = View.VISIBLE
        controls.cutCanvasMainPanel.visibility = View.VISIBLE
        controls.cutCanvasAspectPanel.visibility = View.GONE

        canvasView.enterCutCanvasMode()
        updateCutCanvasToolHighlights()
    }

    private fun exitCutCanvasMode() {
        val controls = binding.cutCanvasControls
        controls.cutCanvasRoot.visibility = View.GONE
        controls.cutCanvasMainPanel.visibility = View.VISIBLE
        controls.cutCanvasAspectPanel.visibility = View.GONE

        canvasView.onCutCanvasBoundsChanged = null
        canvasView.onCutCanvasAngleSynced = null
        canvasView.exitCutCanvasMode()

        if (canvasView.getSelectedLayer() != null) {
            showPropertiesMenu()
        } else {
            showInsertMenu()
        }
    }

    private fun applyCutCanvas() {
        binding.loadingOverlay.visibility = View.VISIBLE
        lifecycleScope.launch(Dispatchers.Default) {
            try {
                val (croppedBitmap, outW, outH) = canvasView.createCutCanvasBackgroundBitmap()
                withContext(Dispatchers.Main) {
                    canvasView.commitCutCanvas(croppedBitmap, outW, outH)
                    binding.cutCanvasControls.cutCanvasRoot.visibility = View.GONE
                    binding.cutCanvasControls.cutCanvasMainPanel.visibility = View.VISIBLE
                    binding.cutCanvasControls.cutCanvasAspectPanel.visibility = View.GONE
                    canvasView.onCutCanvasBoundsChanged = null
                    canvasView.onCutCanvasAngleSynced = null
                    if (canvasView.getSelectedLayer() != null) {
                        showPropertiesMenu()
                    } else {
                        showInsertMenu()
                    }
                    Toast.makeText(this@EditorActivity, "Canvas cropped to ${outW} × ${outH}", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@EditorActivity, "Cut Canvas failed: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
                }
            } finally {
                withContext(Dispatchers.Main) {
                    binding.loadingOverlay.visibility = View.GONE
                }
            }
        }
    }

    private fun showCutCanvasAspectPanel() {
        val controls = binding.cutCanvasControls
        controls.cutCanvasMainPanel.visibility = View.GONE
        controls.cutCanvasAspectPanel.visibility = View.VISIBLE
        updateCutCanvasOrientationUI()
        rebuildCutCanvasAspectStrip()
        canvasView.post { canvasView.centerCutCanvasInViewport() }
    }

    private fun hideCutCanvasAspectPanel() {
        val controls = binding.cutCanvasControls
        controls.cutCanvasAspectPanel.visibility = View.GONE
        controls.cutCanvasMainPanel.visibility = View.VISIBLE
        updateCutCanvasToolHighlights()
        canvasView.post { canvasView.centerCutCanvasInViewport() }
    }

    private fun onCutCanvasOrientationChanged() {
        updateCutCanvasOrientationUI()
        val preset = cutAspectPresets.find { it.id == selectedCutAspectId }
        if (preset != null) {
            val ratio = if (isCutCanvasHorizontal) {
                preset.portraitH / preset.portraitW
            } else {
                preset.portraitW / preset.portraitH
            }
            canvasView.setCutCanvasAspectRatio(ratio, locked = true)
        }
        rebuildCutCanvasAspectStrip()
    }

    private fun updateCutCanvasToolHighlights() {
        val controls = binding.cutCanvasControls
        val defaultTint = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this, R.attr.appIconTint)
        val activeTint = Color.parseColor("#00BCD4")

        controls.ivCutAspect.setColorFilter(if (canvasView.isCutCanvasAspectLocked()) activeTint else defaultTint)
        controls.ivCutMirrorH.setColorFilter(if (canvasView.isCutCanvasMirrorH()) activeTint else defaultTint)
        controls.ivCutMirrorV.setColorFilter(if (canvasView.isCutCanvasMirrorV()) activeTint else defaultTint)
    }

    private fun updateCutCanvasOrientationUI() {
        val controls = binding.cutCanvasControls
        val defaultTint = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this, R.attr.appIconTint)
        val activeTint = Color.parseColor("#00BCD4")
        val cardBg = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this, R.attr.appButtonBgColor)
        val borderDefault = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this, R.attr.appButtonBorderColor)

        fun styleOrient(iv: android.widget.ImageView, selected: Boolean) {
            iv.setColorFilter(if (selected) activeTint else defaultTint)
            iv.background = GradientDrawable().apply {
                cornerRadius = dpToPx(8).toFloat()
                setColor(if (selected) Color.argb(40, 0, 188, 212) else cardBg)
                setStroke(dpToPx(1), if (selected) activeTint else borderDefault)
            }
        }

        styleOrient(controls.btnCutOrientVertical, !isCutCanvasHorizontal)
        styleOrient(controls.btnCutOrientHorizontal, isCutCanvasHorizontal)
    }

    private fun rebuildCutCanvasAspectStrip() {
        val container = binding.cutCanvasControls.cutAspectRatioContainer
        container.removeAllViews()

        val iconTint = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this, R.attr.appIconTint)
        val textPrimary = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this, R.attr.appTextColorPrimary)
        val cardBg = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this, R.attr.appButtonBgColor)
        val borderDefault = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this, R.attr.appButtonBorderColor)
        val activeAccent = Color.parseColor("#00BCD4")

        fun createCardBackground(selected: Boolean): GradientDrawable {
            return GradientDrawable().apply {
                cornerRadius = dpToPx(8).toFloat()
                setColor(if (selected) Color.argb(38, 0, 188, 212) else cardBg)
                setStroke(dpToPx(if (selected) 2 else 1), if (selected) activeAccent else borderDefault)
            }
        }

        fun createItemCard(selected: Boolean, onClick: () -> Unit): LinearLayout {
            return LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dpToPx(58), dpToPx(56)).apply {
                    marginEnd = dpToPx(6)
                }
                setPadding(dpToPx(4), dpToPx(4), dpToPx(4), dpToPx(4))
                background = createCardBackground(selected)
                isClickable = true
                isFocusable = true
                setOnClickListener { onClick() }
            }
        }

        // 1. Lock / Unlock toggle button (alternates between ic_lock and ic_lock_open)
        val isLocked = canvasView.isCutCanvasAspectLocked()
        val lockCard = createItemCard(isLocked) {
            val nextLocked = !canvasView.isCutCanvasAspectLocked()
            canvasView.setCutCanvasAspectLocked(nextLocked)
            if (!nextLocked) {
                selectedCutAspectId = null
            }
            rebuildCutCanvasAspectStrip()
        }
        lockCard.addView(android.widget.ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dpToPx(22), dpToPx(22))
            setImageResource(if (isLocked) R.drawable.ic_lock else R.drawable.ic_lock_open)
            setColorFilter(if (isLocked) activeAccent else iconTint)
        })
        lockCard.addView(TextView(this).apply {
            text = if (isLocked) "Lock" else "Unlock"
            textSize = 10f
            setTextColor(if (isLocked) activeAccent else textPrimary)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dpToPx(3)
            }
        })
        container.addView(lockCard)

        // 2. Original Ratio button (icon)
        val isOriginalSelected = selectedCutAspectId == "ORIGINAL" && isLocked
        val origCard = createItemCard(isOriginalSelected) {
            selectedCutAspectId = "ORIGINAL"
            canvasView.setCutCanvasAspectRatio(canvasView.getCutCanvasOriginalRatio(), locked = true)
            rebuildCutCanvasAspectStrip()
        }
        origCard.addView(android.widget.ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dpToPx(22), dpToPx(22))
            setImageResource(R.drawable.ic_crop_original)
            setColorFilter(if (isOriginalSelected) activeAccent else iconTint)
        })
        origCard.addView(TextView(this).apply {
            text = "Asli"
            textSize = 10f
            setTextColor(if (isOriginalSelected) activeAccent else textPrimary)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dpToPx(3)
            }
        })
        container.addView(origCard)

        // 3. Ratio preset thumbnails (1x1, 1x2, 2x3, 3x4, 4x5, 5x7, 8.5x11, 9x16, 10x16)
        val maxThumbPx = dpToPx(22).toFloat()
        for (preset in cutAspectPresets) {
            val isSelected = selectedCutAspectId == preset.id && isLocked
            val wVal = if (isCutCanvasHorizontal) preset.portraitH else preset.portraitW
            val hVal = if (isCutCanvasHorizontal) preset.portraitW else preset.portraitH
            val ratio = wVal / hVal
            val label = if (isCutCanvasHorizontal) preset.landscapeLabel else preset.portraitLabel

            val card = createItemCard(isSelected) {
                selectedCutAspectId = preset.id
                canvasView.setCutCanvasAspectRatio(ratio, locked = true)
                rebuildCutCanvasAspectStrip()
            }

            // Proportional thumbnail preview frame inside a fixed 24x24dp box
            val thumbWrapper = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(dpToPx(24), dpToPx(24))
            }
            val thumbW: Int
            val thumbH: Int
            if (ratio >= 1f) {
                thumbW = maxThumbPx.toInt()
                thumbH = (maxThumbPx / ratio).toInt().coerceAtLeast(dpToPx(8))
            } else {
                thumbH = maxThumbPx.toInt()
                thumbW = (maxThumbPx * ratio).toInt().coerceAtLeast(dpToPx(8))
            }
            val thumbBox = View(this).apply {
                layoutParams = FrameLayout.LayoutParams(thumbW, thumbH, Gravity.CENTER)
                background = GradientDrawable().apply {
                    cornerRadius = dpToPx(2).toFloat()
                    setColor(if (isSelected) Color.argb(60, 0, 188, 212) else Color.TRANSPARENT)
                    setStroke(dpToPx(1).coerceAtLeast(2), if (isSelected) activeAccent else iconTint)
                }
            }
            thumbWrapper.addView(thumbBox)
            card.addView(thumbWrapper)

            card.addView(TextView(this).apply {
                text = label
                textSize = 10f
                setTextColor(if (isSelected) activeAccent else textPrimary)
                gravity = Gravity.CENTER
                maxLines = 1
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dpToPx(2)
                }
            })

            container.addView(card)
        }
    }

    private val importTextureLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let {
            try {
                val inputStream = contentResolver.openInputStream(it)
                val bitmap = android.graphics.BitmapFactory.decodeStream(inputStream)
                val layer = canvasView.getSelectedLayer()
                val stylableLayer = layer as? StylableLayer
                if (bitmap != null && stylableLayer != null) {
                     stylableLayer.textureBitmap = bitmap
                     stylableLayer.textureOffsetX = 0f
                     stylableLayer.textureOffsetY = 0f
                     stylableLayer.isGradient = false
                     canvasView.invalidate()
                     showTextureMenu() // Refresh to show controls
                     Toast.makeText(this, "Texture Applied", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Toast.makeText(this, "Failed to load texture", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showEraseMenu() {
        val container = prepareContainer()
        // A folder selection erases every child at once, so any stylable child is enough.
        if (canvasView.getSelectedLayers().none { it is StylableLayer }) return

        canvasView.setEraseLayerMode(true)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setPadding(16, 16, 16, 16)
        }

        val s1 = createSlider("Size: ${canvasView.layerEraseSize.toInt()}", canvasView.layerEraseSize.toInt(), 200) {
            canvasView.layerEraseSize = it.toFloat().coerceAtLeast(1f)
        }
        val tv1 = s1.findViewWithTag<TextView>("SLIDER_LABEL")
        val sb1 = s1.findViewWithTag<SeekBar>("SLIDER_BAR")
        sb1?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                val value = p.coerceAtLeast(1)
                canvasView.layerEraseSize = value.toFloat()
                tv1?.text = "Size: $value"
                canvasView.invalidate()
            }
            override fun onStartTrackingTouch(s: SeekBar?) {
                canvasView.showEraseSizePreview = true
                canvasView.invalidate()
            }
            override fun onStopTrackingTouch(s: SeekBar?) {
                canvasView.showEraseSizePreview = false
                canvasView.invalidate()
            }
        })
        layout.addView(s1)

        val s2 = createSlider("Opacity: ${canvasView.layerEraseOpacity}", canvasView.layerEraseOpacity, 255) {
            canvasView.layerEraseOpacity = it
        }
        val tv2 = s2.findViewWithTag<TextView>("SLIDER_LABEL")
        val sb2 = s2.findViewWithTag<SeekBar>("SLIDER_BAR")
        sb2?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                canvasView.layerEraseOpacity = p
                tv2?.text = "Opacity: $p"
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        layout.addView(s2)

        val s3 = createSlider("Hardness: ${canvasView.layerEraseHardness.toInt()}%", canvasView.layerEraseHardness.toInt(), 100) {
            canvasView.layerEraseHardness = it.toFloat()
        }
        val tv3 = s3.findViewWithTag<TextView>("SLIDER_LABEL")
        val sb3 = s3.findViewWithTag<SeekBar>("SLIDER_BAR")
        sb3?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                canvasView.layerEraseHardness = p.toFloat()
                tv3?.text = "Hardness: $p%"
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        layout.addView(s3)

        container.addView(layout)
    }

    // --- SIDEBAR LOGIC ---
    private fun setupSidebarSubMenu(header: View, content: View, arrow: ImageView) {
        header.setOnClickListener {
            val parent = header.parent as? android.view.ViewGroup ?: content.parent as? android.view.ViewGroup
            parent?.let {
                android.transition.TransitionManager.beginDelayedTransition(it, android.transition.AutoTransition().apply {
                    duration = 200
                })
            }
            if (content.visibility == View.VISIBLE) {
                content.visibility = View.GONE
                arrow.animate().rotation(0f).setDuration(200).start()
            } else {
                val allSubMenus = listOf(
                    Triple(sidebarBinding.headerSubMenuSave, sidebarBinding.contentSubMenuSave, sidebarBinding.ivSaveArrow),
                    Triple(sidebarBinding.headerSubMenuInsert, sidebarBinding.contentSubMenuInsert, sidebarBinding.ivInsertArrow),
                    Triple(sidebarBinding.headerSubMenuEdit, sidebarBinding.contentSubMenuEdit, sidebarBinding.ivEditArrow)
                )
                for ((_, otherContent, otherArrow) in allSubMenus) {
                    if (otherContent != content && otherContent.visibility == View.VISIBLE) {
                        otherContent.visibility = View.GONE
                        otherArrow.animate().rotation(0f).setDuration(200).start()
                    }
                }
                content.visibility = View.VISIBLE
                arrow.animate().rotation(180f).setDuration(200).start()
            }
        }
    }

    private fun showSaveSidebar() {
        binding.saveSidebar.root.visibility = View.VISIBLE
        resetSidebarUI()

        sidebarBinding.viewOverlay.setOnClickListener {
            binding.saveSidebar.root.visibility = View.GONE
        }

        setupSidebarSubMenu(sidebarBinding.headerSubMenuSave, sidebarBinding.contentSubMenuSave, sidebarBinding.ivSaveArrow)
        setupSidebarSubMenu(sidebarBinding.headerSubMenuInsert, sidebarBinding.contentSubMenuInsert, sidebarBinding.ivInsertArrow)
        setupSidebarSubMenu(sidebarBinding.headerSubMenuEdit, sidebarBinding.contentSubMenuEdit, sidebarBinding.ivEditArrow)

        sidebarBinding.btnSaveProjectOption.setOnClickListener {
            sidebarBinding.layoutSaveOptions.visibility = View.GONE
            sidebarBinding.layoutSaveProjectForm.visibility = View.VISIBLE

            if (!currentProjectName.isNullOrEmpty()) {
                sidebarBinding.etProjectName.setText(currentProjectName)
            }
        }

        sidebarBinding.btnChangeBaseImage.setOnClickListener {
            changeBaseImageLauncher.launch("image/*")
        }

        sidebarBinding.btnSaveFileOption.setOnClickListener {
            sidebarBinding.layoutSaveOptions.visibility = View.GONE
            sidebarBinding.layoutSaveFileForm.visibility = View.VISIBLE

            if (!currentProjectName.isNullOrEmpty()) {
                sidebarBinding.etFileName.setText(currentProjectName)
            }

            // Setup Spinner
            val formats = arrayOf("PNG", "JPG", "WEBP")
            val adapter = android.widget.ArrayAdapter(this, R.layout.item_spinner, formats)
            adapter.setDropDownViewResource(R.layout.item_spinner_dropdown)
            sidebarBinding.spinnerFormat.adapter = adapter

            sidebarBinding.spinnerFormat.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p0: android.widget.AdapterView<*>?, p1: View?, pos: Int, p3: Long) {
                    val fmt = formats[pos]
                    if (fmt == "PNG") sidebarBinding.qualityContainer.visibility = View.GONE
                    else sidebarBinding.qualityContainer.visibility = View.VISIBLE
                }
                override fun onNothingSelected(p0: android.widget.AdapterView<*>?) {}
            }

            // Setup Export Scale Spinner
            val scales = arrayOf("1x", "2x", "3x", "4x")
            val scaleAdapter = android.widget.ArrayAdapter(this, R.layout.item_spinner, scales)
            scaleAdapter.setDropDownViewResource(R.layout.item_spinner_dropdown)
            sidebarBinding.spinnerExportScale.adapter = scaleAdapter
        }

        sidebarBinding.btnMinusQuality?.setOnClickListener {
            if (sidebarBinding.seekBarQuality.progress > 0) sidebarBinding.seekBarQuality.progress -= 1
        }
        sidebarBinding.btnPlusQuality?.setOnClickListener {
            if (sidebarBinding.seekBarQuality.progress < sidebarBinding.seekBarQuality.max) sidebarBinding.seekBarQuality.progress += 1
        }
        sidebarBinding.seekBarQuality.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                sidebarBinding.tvQualityLabel.text = "Quality: $p%"
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })

        // RAW Panel Controls
        sidebarBinding.btnLoadRaw.setOnClickListener {
            loadRawLauncher.launch("image/*")
        }

        sidebarBinding.btnOpenSettings.setOnClickListener {
            val intent = Intent(this, SettingsActivity::class.java)
            startActivity(intent)
        }

        if (canvasView.isRawPanelLoaded()) {
            sidebarBinding.layoutRawControls.visibility = View.VISIBLE
        } else {
            sidebarBinding.layoutRawControls.visibility = View.GONE
        }

        val rawModes = arrayOf("Load Beside Canvas", "Load on top Canvas")
        val rawAdapter = android.widget.ArrayAdapter(this, R.layout.item_spinner, rawModes)
        rawAdapter.setDropDownViewResource(R.layout.item_spinner_dropdown)
        sidebarBinding.spinnerRawMode.adapter = rawAdapter

        val currentModePos = if (canvasView.rawPanelMode == AstralCanvasView.RawPanelMode.BESIDE) 0 else 1
        sidebarBinding.spinnerRawMode.setSelection(currentModePos)

        sidebarBinding.spinnerRawMode.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p0: android.widget.AdapterView<*>?, p1: View?, pos: Int, p3: Long) {
                canvasView.rawPanelMode = if (pos == 0) AstralCanvasView.RawPanelMode.BESIDE else AstralCanvasView.RawPanelMode.ON_TOP
                canvasView.invalidate()
            }
            override fun onNothingSelected(p0: android.widget.AdapterView<*>?) {}
        }

        sidebarBinding.seekBarRawOpacity.progress = canvasView.rawPanelOpacity
        sidebarBinding.tvRawOpacityLabel.text = "RAW Opacity: ${(canvasView.rawPanelOpacity / 2.55f).toInt()}%"

        sidebarBinding.btnMinusRawOpacity?.setOnClickListener {
            if (sidebarBinding.seekBarRawOpacity.progress > 0) sidebarBinding.seekBarRawOpacity.progress -= 1
        }
        sidebarBinding.btnPlusRawOpacity?.setOnClickListener {
            if (sidebarBinding.seekBarRawOpacity.progress < sidebarBinding.seekBarRawOpacity.max) sidebarBinding.seekBarRawOpacity.progress += 1
        }
        sidebarBinding.seekBarRawOpacity.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                canvasView.rawPanelOpacity = p
                sidebarBinding.tvRawOpacityLabel.text = "RAW Opacity: ${(p / 2.55f).toInt()}%"
                canvasView.invalidate()
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })

        sidebarBinding.btnRemoveRaw.setOnClickListener {
            canvasView.setRawPanelImage(null)
            sidebarBinding.layoutRawControls.visibility = View.GONE
            Toast.makeText(this, "RAW Panel Removed", Toast.LENGTH_SHORT).show()
        }

        // Back Buttons
        val backAction = {
             sidebarBinding.layoutSaveProjectForm.visibility = View.GONE
             sidebarBinding.layoutSaveFileForm.visibility = View.GONE
             sidebarBinding.layoutSaveOptions.visibility = View.VISIBLE
        }
        sidebarBinding.btnCancelSaveProject.setOnClickListener { backAction() }
        sidebarBinding.btnCancelSaveFile.setOnClickListener { backAction() }

        val settingsPrefs = getSharedPreferences("settings_prefs", MODE_PRIVATE)
        val enableWatermark = settingsPrefs.getBoolean("enable_watermark", false)
        sidebarBinding.btnInsertWatermark.visibility = if (enableWatermark) View.VISIBLE else View.GONE
        sidebarBinding.btnInsertWatermark.setOnClickListener {
            addWatermarkLayer(false)
        }

        sidebarBinding.btnInsertSfxPreset.setOnClickListener {
            showSfxPresetPickerDialog()
        }

        sidebarBinding.btnSuperResolution.setOnClickListener {
            val activeLayer = canvasView.getSelectedLayer()
            if (activeLayer != null) {
                com.astral.typer.utils.UndoManager.saveState(canvasView.getLayers())
                activeLayer.doubleResolution()
                canvasView.invalidate()
                Toast.makeText(this, "Super Resolution applied successfully!", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Silakan pilih layer terlebih dahulu!", Toast.LENGTH_SHORT).show()
            }
        }

        sidebarBinding.btnResizeCanvas.setOnClickListener {
            showResizeCanvasDialog()
        }

        sidebarBinding.btnCutCanvas.setOnClickListener {
            enterCutCanvasMode()
        }

        sidebarBinding.btnConvertToSmartShape.setOnClickListener {
            val activeLayer = canvasView.getSelectedLayer()
            if (activeLayer is TextLayer) {
                convertTextToSmartShape(activeLayer)
            } else {
                Toast.makeText(this, "Fitur ini hanya berlaku pada TextLayer!", Toast.LENGTH_SHORT).show()
            }
        }

        sidebarBinding.btnFlattenLayers.setOnClickListener {
            android.app.AlertDialog.Builder(this)
                .setTitle("Flatten All Layers")
                .setMessage("Are you sure you want to flatten all layers into the base image?")
                .setPositiveButton("Yes") { _, _ ->
                    // Show loading
                    binding.loadingOverlay.visibility = View.VISIBLE
                    // Hide save sidebar
                    binding.saveSidebar.root.visibility = View.GONE

                    lifecycleScope.launch(Dispatchers.Default) {
                        try {
                            // Render combined background and layers to a new Bitmap on the main thread
                            val mergedBitmap = withContext(Dispatchers.Main) {
                                canvasView.renderToBitmap()
                            }

                            withContext(Dispatchers.Main) {
                                // Clear selected layer
                                canvasView.selectLayer(null)

                                // Recycle and clear all layers
                                val layers = canvasView.getLayers()
                                for (layer in layers) {
                                    if (layer is com.astral.typer.models.BrushLayer) {
                                        layer.bitmap.recycle()
                                        layer.eraseMask?.recycle()
                                    } else if (layer is com.astral.typer.models.ImageLayer) {
                                        layer.bitmap.recycle()
                                        layer.eraseMask?.recycle()
                                    } else if (layer is com.astral.typer.models.TextLayer) {
                                        layer.eraseMask?.recycle()
                                        layer.recycleCache()
                                    } else if (layer is StylableLayer) {
                                        layer.eraseMask?.recycle()
                                    }
                                }
                                layers.clear()

                                // Set as new background image (this splits it into backgroundTiles)
                                canvasView.setBackgroundImage(mergedBitmap)

                                // Since setBackgroundImage makes independent tiles from mergedBitmap, we can recycle it!
                                mergedBitmap.recycle()

                                // Clear all undo/redo history to prevent any state mismatches or OOM
                                com.astral.typer.utils.UndoManager.clearMemory()

                                // Force redraw
                                canvasView.invalidate()

                                Toast.makeText(this@EditorActivity, "Layers flattened successfully!", Toast.LENGTH_SHORT).show()
                            }
                        } catch (e: Exception) {
                            e.printStackTrace()
                            withContext(Dispatchers.Main) {
                                Toast.makeText(this@EditorActivity, "Flatten failed: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
                            }
                        } finally {
                            withContext(Dispatchers.Main) {
                                binding.loadingOverlay.visibility = View.GONE
                            }
                        }
                    }
                }
                .setNegativeButton("No", null)
                .show()
        }

        // CONFIRM ACTIONS
        sidebarBinding.btnConfirmSaveProject.setOnClickListener {
            val name = sidebarBinding.etProjectName.text.toString()
            if (name.isBlank()) {
                Toast.makeText(this, "Enter project name", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            // Check permissions for better chance at Public storage
            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) {
                if (checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE), 1001)
                    return@setOnClickListener
                }
            }

            if (ProjectManager.projectExists(this, name)) {
                android.app.AlertDialog.Builder(this)
                    .setTitle("Peringatan")
                    .setMessage("Sudah ada project dengan nama yang sama, apakah ingin tetap menyimpan?")
                    .setPositiveButton("Ya") { _, _ ->
                        performProjectSave(name)
                    }
                    .setNegativeButton("Batal", null)
                    .show()
            } else {
                performProjectSave(name)
            }
        }

        sidebarBinding.btnConfirmSaveFile.setOnClickListener {
            val name = sidebarBinding.etFileName.text.toString()
             if (name.isBlank()) {
                Toast.makeText(this, "Enter file name", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            // Check permissions for older Androids
            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) {
                if (checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE), 1001)
                    return@setOnClickListener
                }
            }

            val formatStr = sidebarBinding.spinnerFormat.selectedItem.toString()
            val quality = sidebarBinding.seekBarQuality.progress

            val scaleStr = sidebarBinding.spinnerExportScale.selectedItem?.toString() ?: "1x"
            val scale = when(scaleStr) {
                "2x" -> 2f
                "3x" -> 3f
                "4x" -> 4f
                else -> 1f
            }

            // Show Loading
            binding.loadingOverlay.visibility = View.VISIBLE

            val ext = formatStr.lowercase()
            val filename = "$name.$ext"
            val mimeType = "image/$ext"

            // Export raster image (PNG, JPG, WEBP)
            val bitmap = canvasView.renderToBitmap(scale) // Upscaled resolution - Main Thread

            val compressFormat = when(formatStr) {
                "JPG" -> android.graphics.Bitmap.CompressFormat.JPEG
                "WEBP" -> if (android.os.Build.VERSION.SDK_INT >= 30) android.graphics.Bitmap.CompressFormat.WEBP_LOSSLESS else android.graphics.Bitmap.CompressFormat.WEBP
                else -> android.graphics.Bitmap.CompressFormat.PNG
            }

            lifecycleScope.launch(Dispatchers.IO) {
                var exported = false
                try {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        val contentValues = android.content.ContentValues().apply {
                            put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, filename)
                            put(android.provider.MediaStore.Images.Media.MIME_TYPE, mimeType)
                            put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, android.os.Environment.DIRECTORY_PICTURES)
                        }
                        val uri = contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
                        if (uri != null) {
                            contentResolver.openOutputStream(uri).use { stream ->
                                if (stream != null) {
                                    bitmap.compress(compressFormat, quality, stream)
                                    exported = true
                                }
                            }
                        }
                    } else {
                        // Pre-Q MediaStore ignores DISPLAY_NAME on insert and generates a
                        // millisecond timestamp name instead, so write the file directly and index it.
                        val picturesDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_PICTURES)
                        if (picturesDir != null) {
                            if (!picturesDir.exists()) picturesDir.mkdirs()
                            var target = java.io.File(picturesDir, filename)
                            var copyIndex = 1
                            while (target.exists()) {
                                target = java.io.File(picturesDir, "$name (${copyIndex++}).$ext")
                            }
                            java.io.FileOutputStream(target).use { stream ->
                                bitmap.compress(compressFormat, quality, stream)
                            }
                            android.media.MediaScannerConnection.scanFile(
                                this@EditorActivity,
                                arrayOf(target.absolutePath),
                                arrayOf(mimeType),
                                null
                            )
                            exported = true
                        }
                    }

                    withContext(Dispatchers.Main) {
                        if (exported) {
                            Toast.makeText(this@EditorActivity, "File Exported!", Toast.LENGTH_SHORT).show()
                            showSaveStatusBadge("Project Exported")
                            binding.saveSidebar.root.visibility = View.GONE
                        } else {
                            Toast.makeText(this@EditorActivity, "Failed to create file", Toast.LENGTH_SHORT).show()
                        }
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(this@EditorActivity, "Export Failed", Toast.LENGTH_SHORT).show()
                    }
                } finally {
                    bitmap.recycle()
                    withContext(Dispatchers.Main) {
                        binding.loadingOverlay.visibility = View.GONE
                    }
                }
            }
        }
    }

    private val saveStatusHideRunnable = Runnable {
        if (!::binding.isInitialized) return@Runnable
        binding.tvSaveStatusBadge.animate()
            .alpha(0f)
            .setDuration(300L)
            .withEndAction {
                binding.tvSaveStatusBadge.visibility = View.GONE
            }
            .start()
    }

    private fun showSaveStatusBadge(message: String) {
        if (!::binding.isInitialized) return
        val badge = binding.tvSaveStatusBadge
        badge.removeCallbacks(saveStatusHideRunnable)
        badge.animate().cancel()

        val bgThemeColor = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this, R.attr.appBackgroundColor)
        val isLightTheme = androidx.core.graphics.ColorUtils.calculateLuminance(bgThemeColor) > 0.5
        val pillFillColor = if (isLightTheme) Color.parseColor("#EE1B5E20") else Color.parseColor("#E62E7D32")
        val pillStrokeColor = if (isLightTheme) Color.parseColor("#FF43A047") else Color.parseColor("#FF81C784")

        badge.text = message
        badge.setTextColor(Color.WHITE)
        badge.background = GradientDrawable().apply {
            setColor(pillFillColor)
            setStroke(dpToPx(1), pillStrokeColor)
            cornerRadius = dpToPx(8).toFloat()
        }
        badge.alpha = 0f
        badge.visibility = View.VISIBLE
        badge.animate()
            .alpha(1f)
            .setDuration(200L)
            .start()

        badge.postDelayed(saveStatusHideRunnable, 15_000L)
    }

    private fun performProjectSave(name: String) {
        // Show Loading
        binding.loadingOverlay.visibility = View.VISIBLE

        // Capture Data on Main Thread
        val layersToSave = canvasView.getLayers().toMutableList()
        val sourceProject = currentProjectName
        // If saving under a new name or background was modified, force capture background bitmap
        val isSaveAs = (!sourceProject.isNullOrEmpty() && sourceProject != name)
        val bgBitmap = if (canvasView.isBackgroundModified || isSaveAs || sourceProject.isNullOrEmpty()) {
            canvasView.getBackgroundImage()
        } else {
            null
        }
        val w = canvasView.canvasWidth
        val h = canvasView.canvasHeight

        // Generate Thumbnail directly at thumbnail scale to avoid OOM on large canvases (e.g. 27000px)
        val thumbW = 300
        val thumbScale = if (w > 0) thumbW.toFloat() / w.toFloat() else 1f
        val thumbnail = try {
            canvasView.renderToBitmap(thumbScale)
        } catch (e: Throwable) {
            e.printStackTrace()
            null
        }

        // Save logic
        lifecycleScope.launch(Dispatchers.IO) {
            var success = false
            try {
                success = ProjectManager.saveProject(
                    this@EditorActivity,
                    layersToSave,
                    w,
                    h,
                    Color.WHITE,
                    bgBitmap,
                    name,
                    thumbnail,
                    parentFolderName,
                    sourceProjectName = sourceProject
                )
                if (success) {
                    ProjectManager.clearSessionRecovery(this@EditorActivity)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                // Recycle temporary bitmaps
                bgBitmap?.recycle()
                thumbnail?.recycle()
            }

            withContext(Dispatchers.Main) {
                binding.loadingOverlay.visibility = View.GONE
                if (success) {
                    canvasView.isBackgroundModified = false
                    currentProjectName = name
                    Toast.makeText(this@EditorActivity, "Project Saved", Toast.LENGTH_SHORT).show()
                    showSaveStatusBadge("Project Saved")
                    binding.saveSidebar.root.visibility = View.GONE
                } else {
                    Toast.makeText(this@EditorActivity, "Save Failed", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun resetSidebarUI() {
        sidebarBinding.layoutSaveOptions.visibility = View.VISIBLE
        sidebarBinding.layoutSaveProjectForm.visibility = View.GONE
        sidebarBinding.layoutSaveFileForm.visibility = View.GONE

        sidebarBinding.contentSubMenuSave.visibility = View.GONE
        sidebarBinding.ivSaveArrow.rotation = 0f
        sidebarBinding.contentSubMenuInsert.visibility = View.GONE
        sidebarBinding.ivInsertArrow.rotation = 0f
        sidebarBinding.contentSubMenuEdit.visibility = View.GONE
        sidebarBinding.ivEditArrow.rotation = 0f
    }


    private var inpaintToolbar: android.widget.LinearLayout? = null

    private fun toggleInpaintMode() {
        isInpaintMode = !isInpaintMode

        if (isInpaintMode) {
            binding.btnEraser.setImageResource(R.drawable.ic_pencil)
            binding.btnEraser.setColorFilter(Color.CYAN) // Active Indicator
            canvasView.setInpaintMode(true)
            // Toast.makeText(this, "Inpaint Mode: Draw over object to erase", Toast.LENGTH_SHORT).show()

            // Trigger Lazy Pre-warming in background safely
            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    val p = com.astral.typer.utils.LaMaProcessor(this@EditorActivity)
                    if (p.isModelAvailable()) {
                        p.warmUp()
                    }
                } catch (e: Exception) {
                    android.util.Log.e("EditorActivity", "Inpaint pre-warm failed", e)
                }
            }

            // Hide bottom menu in inpaint mode?
            binding.bottomMenuContainer.visibility = View.GONE
            hidePropertyDetail()

            // Deselect any layer
            canvasView.selectLayer(null)

            // Add Apply Button
            val btn = android.widget.Button(this).apply {
                text = "APPLY"
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                textSize = 16f
                setTypeface(null, Typeface.BOLD)
                background = GradientDrawable().apply {
                    setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor)); setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor)) // Dark gray
                    cornerRadius = dpToPx(20).toFloat()
                    setStroke(dpToPx(2), Color.WHITE)
                }
                layoutParams = FrameLayout.LayoutParams(
                    dpToPx(120),
                    dpToPx(48)
                ).apply {
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    setMargins(0, 0, 0, dpToPx(32))
                }
                setOnClickListener {
                    val regions = canvasView.getInpaintMaskRegions()
                    if (inpaintManager.isCloudEngine()) {
                        startCloudInpaint(regions)
                    } else {
                        performInpaint(regions) {
                            canvasView.clearInpaintMask()
                        }
                    }
                }
            }
            binding.canvasContainer.addView(btn)
            btnApplyInpaint = btn

            // Add Inpaint Toolbar (Brush, Eraser, Lasso, Touch)
            showInpaintToolbar()

        } else {
            binding.btnEraser.setImageResource(R.drawable.ic_eraser)
            binding.btnEraser.setColorFilter(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appIconTint)) // Inactive Indicator
            canvasView.setInpaintMode(false)
            binding.bottomMenuContainer.visibility = View.VISIBLE
            showInsertMenu()

            // Remove Apply Button
            btnApplyInpaint?.let {
                binding.canvasContainer.removeView(it)
                btnApplyInpaint = null
            }
            // Remove Toolbar
            removeInpaintToolbar()
            canvasView.clearInpaintMask()
            canvasView.clearInpaintMaskHistory()
            canvasView.inpaintMaskExpand = 0
            canvasView.magicWandExpand = 0
        }
    }

    private fun showInpaintToolbar() {
        if (inpaintToolbar != null) return

        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL // Changed to Vertical to stack slider and buttons
            gravity = Gravity.CENTER
            // Consume touches on empty toolbar areas so they never fall through to the canvas below
            isClickable = true
            isFocusable = true
            // Dynamic theme panel background
            background = androidx.core.content.ContextCompat.getDrawable(this@EditorActivity, R.drawable.bg_panel_dynamic)
            setPadding(16, 16, 16, 16)

            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                setMargins(0, 0, 0, dpToPx(90)) // Above Apply button
            }
        }

        // --- Engine Selector ---
        val lamaProcessor = com.astral.typer.utils.LaMaProcessor(this)
        val isLamaAvailable = lamaProcessor.isModelAvailable()

        val engineLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(0,0,0,16)
            }
        }

        val modes = ArrayList<String>()
        modes.add("Hybrid (Auto)")
        modes.add("OpenCV (Telea)")
        // modes.add("Content-Aware Fill") // Hidden for now as it is not ready
        modes.add("Smart Solid Fill")
        if (isLamaAvailable) {
            modes.add("LaMa (AI)")
        }
        // 3rd-party providers only show up once they are enabled in Settings.
        for (provider in com.astral.typer.utils.AiInpaintProvider.values()) {
            if (com.astral.typer.utils.AiInpaintClient(this, provider).isEnabled()) {
                modes.add(provider.displayName)
            }
        }

        val spinner = android.widget.Spinner(this).apply {
            backgroundTintList = android.content.res.ColorStateList.valueOf(
                com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appIconTint)
            )
        }
        val adapter = android.widget.ArrayAdapter(this, R.layout.item_spinner, modes)
        adapter.setDropDownViewResource(R.layout.item_spinner_dropdown)
        spinner.adapter = adapter

        // Set initial selection based on inpaintManager.getEngine()
        val currentEngine = inpaintManager.getEngine()
        val defaultIdx = when (currentEngine) {
            InpaintManager.Engine.HYBRID -> modes.indexOfFirst { it.contains("Hybrid") }
            InpaintManager.Engine.OPENCV -> modes.indexOfFirst { it.contains("OpenCV") }
            InpaintManager.Engine.PATCHMATCH -> modes.indexOfFirst { it.contains("Content-Aware") }
            InpaintManager.Engine.SMART_SOLID -> modes.indexOfFirst { it.contains("Smart Solid") }
            InpaintManager.Engine.LAMA -> modes.indexOfFirst { it.contains("LaMa") }
            InpaintManager.Engine.WAVESPEED -> modes.indexOfFirst { it.contains("Wavespeed") }
            InpaintManager.Engine.FAL -> modes.indexOfFirst { it.contains("Fal") }
            InpaintManager.Engine.AGNES -> modes.indexOfFirst { it.contains("Agnes") }
            InpaintManager.Engine.RUNWARE -> modes.indexOfFirst { it.contains("Runware") }
            InpaintManager.Engine.POLLINATIONS -> modes.indexOfFirst { it.contains("Pollinations") }
        }
        if (defaultIdx >= 0) {
            spinner.setSelection(defaultIdx)
        } else {
            spinner.setSelection(0)
            inpaintManager.setEngine(InpaintManager.Engine.HYBRID)
        }

        fun updateDetectButtonForEngine() {
            val detectVisible = !inpaintManager.isCloudEngine()
            binding.canvasContainer.findViewWithTag<View>("INPAINT_DETECT_BTN")?.visibility =
                if (detectVisible) View.VISIBLE else View.GONE
        }

        spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p0: android.widget.AdapterView<*>?, p1: View?, pos: Int, p3: Long) {
                val selectedMode = modes[pos]
                when {
                    selectedMode.contains("Hybrid") -> {
                        inpaintManager.setEngine(InpaintManager.Engine.HYBRID)
                    }
                    selectedMode.contains("OpenCV") -> {
                        inpaintManager.setEngine(InpaintManager.Engine.OPENCV)
                    }
                    selectedMode.contains("Content-Aware") -> {
                        inpaintManager.setEngine(InpaintManager.Engine.PATCHMATCH)
                    }
                    selectedMode.contains("Smart Solid") -> {
                        inpaintManager.setEngine(InpaintManager.Engine.SMART_SOLID)
                    }
                    selectedMode.contains("LaMa") -> {
                        inpaintManager.setEngine(InpaintManager.Engine.LAMA)
                    }
                    selectedMode.contains("Wavespeed") -> {
                        inpaintManager.setEngine(InpaintManager.Engine.WAVESPEED)
                    }
                    selectedMode.contains("Fal") -> {
                        inpaintManager.setEngine(InpaintManager.Engine.FAL)
                    }
                    selectedMode.contains("Agnes") -> {
                        inpaintManager.setEngine(InpaintManager.Engine.AGNES)
                    }
                    selectedMode.contains("Runware") -> {
                        inpaintManager.setEngine(InpaintManager.Engine.RUNWARE)
                    }
                    selectedMode.contains("Pollinations") -> {
                        inpaintManager.setEngine(InpaintManager.Engine.POLLINATIONS)
                    }
                }
                updateDetectButtonForEngine()
                val selectedProvider = InpaintManager.providerFor(inpaintManager.getEngine())
                if (selectedProvider != null) {
                    val client = com.astral.typer.utils.AiInpaintClient(this@EditorActivity, selectedProvider)
                    if (!client.isConfigured()) {
                        Toast.makeText(
                            this@EditorActivity,
                            "Set your ${selectedProvider.displayName} API key in Settings",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
            override fun onNothingSelected(p0: android.widget.AdapterView<*>?) {}
        }

        val tvLabel = TextView(this).apply {
            text = "Engine: "
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
        }
        val btnCompareOriginal = TextView(this).apply {
            text = "Original"
            textSize = 11f
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            setPadding(dpToPx(8), dpToPx(4), dpToPx(8), dpToPx(4))
            background = androidx.core.content.ContextCompat.getDrawable(this@EditorActivity, R.drawable.bg_button_dynamic)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dpToPx(8), 0, 0, 0)
            }
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        v.alpha = 0.6f
                        canvasView.setPreviewOriginalInpaint(true)
                        true
                    }
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                        v.alpha = 1.0f
                        canvasView.setPreviewOriginalInpaint(false)
                        true
                    }
                    else -> false
                }
            }
        }

        engineLayout.addView(tvLabel)
        engineLayout.addView(spinner)
        engineLayout.addView(btnCompareOriginal)
        toolbar.addView(engineLayout)

        // Shared metrics so the Size/Sensitivity and Expand rows line up vertically.
        val controlRowWidth = dpToPx(248)
        val controlLabelWidth = dpToPx(80)
        val controlValueWidth = dpToPx(34)

        // 1. Brush Size / Sensitivity Slider
        val sizeLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(controlRowWidth, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(0,0,0,16)
            }
        }
        val tvSize = TextView(this).apply {
            text = "Size"
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            textSize = 12f
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(controlLabelWidth, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val tvSizeValue = TextView(this).apply {
            text = canvasView.brushSize.toInt().toString()
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            textSize = 12f
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpToPx(8), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(controlValueWidth, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        var inpaintSelectionMode = InpaintSelectionMode.TOUCH

        val sbSize = SeekBar(this).apply {
            max = 100
            progress = canvasView.brushSize.toInt()
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                    if (inpaintSelectionMode == InpaintSelectionMode.MAGIC_WAND) {
                        canvasView.magicWandSensitivity = p.coerceIn(0, 100)
                    } else {
                        val size = p.coerceAtLeast(1).toFloat()
                        canvasView.brushSize = size
                    }
                    tvSizeValue.text = p.toString()
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        val btnMinusSize = TextView(this).apply {
            text = "−"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            background = androidx.core.content.ContextCompat.getDrawable(this@EditorActivity, R.drawable.bg_button_dynamic)
            val btnSize = dpToPx(28)
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize)
            setOnClickListener { if (sbSize.progress > 0) sbSize.progress -= 1 }
        }
        val btnPlusSize = TextView(this).apply {
            text = "+"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            background = androidx.core.content.ContextCompat.getDrawable(this@EditorActivity, R.drawable.bg_button_dynamic)
            val btnSize = dpToPx(28)
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize)
            setOnClickListener { if (sbSize.progress < sbSize.max) sbSize.progress += 1 }
        }
        sizeLayout.addView(tvSize)
        sizeLayout.addView(btnMinusSize)
        sizeLayout.addView(sbSize)
        sizeLayout.addView(btnPlusSize)
        sizeLayout.addView(tvSizeValue)
        toolbar.addView(sizeLayout)

        // 1.5. Expand / Reduce Slider (-40 to +40)
        var isExpandActive = canvasView.inpaintMaskExpand != 0
        var savedExpandValue = if (canvasView.inpaintMaskExpand != 0) canvasView.inpaintMaskExpand else 5

        val expandLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(controlRowWidth, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(0,0,0,16)
            }
            visibility = if (isExpandActive) View.VISIBLE else View.GONE
        }
        val tvExpand = TextView(this).apply {
            text = if (savedExpandValue < 0) "Reduce" else "Expand"
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            textSize = 12f
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(controlLabelWidth, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val tvExpandValue = TextView(this).apply {
            text = savedExpandValue.toString()
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            textSize = 12f
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpToPx(8), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(controlValueWidth, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val sbExpand = SeekBar(this).apply {
            max = 80 // -40 to +40, mapped as (progress - 40)
            progress = savedExpandValue + 40
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                    val value = p - 40
                    savedExpandValue = value
                    if (isExpandActive) {
                        canvasView.inpaintMaskExpand = value
                    }
                    tvExpand.text = if (value < 0) "Reduce" else "Expand"
                    tvExpandValue.text = value.toString()
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        val btnMinusExpand = TextView(this).apply {
            text = "−"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            background = androidx.core.content.ContextCompat.getDrawable(this@EditorActivity, R.drawable.bg_button_dynamic)
            val btnSize = dpToPx(28)
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize)
            setOnClickListener { if (sbExpand.progress > 0) sbExpand.progress -= 1 }
        }
        val btnPlusExpand = TextView(this).apply {
            text = "+"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            background = androidx.core.content.ContextCompat.getDrawable(this@EditorActivity, R.drawable.bg_button_dynamic)
            val btnSize = dpToPx(28)
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize)
            setOnClickListener { if (sbExpand.progress < sbExpand.max) sbExpand.progress += 1 }
        }
        expandLayout.addView(tvExpand)
        expandLayout.addView(btnMinusExpand)
        expandLayout.addView(sbExpand)
        expandLayout.addView(btnPlusExpand)
        expandLayout.addView(tvExpandValue)
        toolbar.addView(expandLayout)

        // 2. Button Container
        val btnContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        // Detect Text Button (if model available)
        if (bubbleProcessor.isModelAvailable()) {
            val btnDetectText = android.widget.LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(16, 8, 16, 8)
                layoutParams = LinearLayout.LayoutParams(dpToPx(60), ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            val ivDetect = android.widget.ImageView(this).apply {
                setImageResource(R.drawable.ic_typer) // Reusing Typer icon
                setColorFilter(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appIconTint))
                layoutParams = LinearLayout.LayoutParams(dpToPx(24), dpToPx(24))
            }
            val tvDetect = TextView(this).apply {
                text = "Text"
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                textSize = 10f
                gravity = Gravity.CENTER
            }
            btnDetectText.addView(ivDetect)
            btnDetectText.addView(tvDetect)
            btnDetectText.setOnClickListener {
                detectTextForInpaint()
            }
            btnDetectText.tag = "INPAINT_DETECT_BTN"
            btnContainer.addView(btnDetectText)
            updateDetectButtonForEngine()
        }

        // Helper to update button visual
        fun updateButtonVisual(btnLayout: LinearLayout, iconRes: Int, text: String) {
             val iv = btnLayout.getChildAt(0) as android.widget.ImageView
             val tv = btnLayout.getChildAt(1) as TextView
             iv.setImageResource(iconRes)
             tv.text = text
        }

        // --- Pair 1: Brush <-> Eraser ---
        val btnBrushEraser = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(16, 8, 16, 8)
            layoutParams = LinearLayout.LayoutParams(dpToPx(60), ViewGroup.LayoutParams.WRAP_CONTENT) // Fixed width to prevent truncation
        }
        val ivBE = android.widget.ImageView(this).apply { setColorFilter(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appIconTint)); layoutParams = LinearLayout.LayoutParams(dpToPx(24), dpToPx(24)) }
        val tvBE = TextView(this).apply { setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary)); textSize = 10f; gravity = Gravity.CENTER }
        btnBrushEraser.addView(ivBE); btnBrushEraser.addView(tvBE)

        // --- Pair 2: Touch <-> Lasso <-> Magic Wand ---
        val btnLassoTouch = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(16, 8, 16, 8)
            layoutParams = LinearLayout.LayoutParams(dpToPx(60), ViewGroup.LayoutParams.WRAP_CONTENT) // Fixed width to prevent truncation
        }
        val ivLT = android.widget.ImageView(this).apply { setColorFilter(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appIconTint)); layoutParams = LinearLayout.LayoutParams(dpToPx(24), dpToPx(24)) }
        val tvLT = TextView(this).apply { setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary)); textSize = 10f; gravity = Gravity.CENTER }
        btnLassoTouch.addView(ivLT); btnLassoTouch.addView(tvLT)

        var isBaseToolEraser = false // true if Eraser, false if Brush

        fun updateState() {
             // Button 1 Visuals
             if (isBaseToolEraser) {
                 updateButtonVisual(btnBrushEraser, R.drawable.ic_eraser, "Eraser")
                 btnBrushEraser.tag = "ERASER"
             } else {
                 updateButtonVisual(btnBrushEraser, R.drawable.ic_pencil, "Brush")
                 btnBrushEraser.tag = "BRUSH"
             }

             // Button 2 Visuals
             when (inpaintSelectionMode) {
                 InpaintSelectionMode.TOUCH -> {
                     updateButtonVisual(btnLassoTouch, R.drawable.ic_hand, "Touch")
                     tvSize.text = "Size"
                     sbSize.progress = canvasView.brushSize.toInt()
                     tvSizeValue.text = canvasView.brushSize.toInt().toString()
                     expandLayout.visibility = if (isExpandActive) View.VISIBLE else View.GONE
                 }
                 InpaintSelectionMode.LASSO -> {
                     updateButtonVisual(btnLassoTouch, R.drawable.ic_lasso, "Lasso")
                     tvSize.text = "Size"
                     sbSize.progress = canvasView.brushSize.toInt()
                     tvSizeValue.text = canvasView.brushSize.toInt().toString()
                     expandLayout.visibility = if (isExpandActive) View.VISIBLE else View.GONE
                 }
                 InpaintSelectionMode.MAGIC_WAND -> {
                     updateButtonVisual(btnLassoTouch, R.drawable.ic_magic_wand, "Wand")
                     tvSize.text = "Sensitivity"
                     sbSize.progress = canvasView.magicWandSensitivity
                     tvSizeValue.text = canvasView.magicWandSensitivity.toString()
                     expandLayout.visibility = if (isExpandActive) View.VISIBLE else View.GONE
                 }
                 InpaintSelectionMode.SMART_SELECT_TEXT -> {
                     updateButtonVisual(btnLassoTouch, R.drawable.ic_smart_select_text, "Smart")
                     tvSize.text = "Size"
                     sbSize.progress = canvasView.brushSize.toInt()
                     tvSizeValue.text = canvasView.brushSize.toInt().toString()
                     expandLayout.visibility = if (isExpandActive) View.VISIBLE else View.GONE
                 }
             }

             // Apply Tool to Canvas
             when (inpaintSelectionMode) {
                 InpaintSelectionMode.TOUCH -> {
                     if (isBaseToolEraser) {
                         canvasView.currentInpaintTool = AstralCanvasView.InpaintTool.ERASER
                     } else {
                         canvasView.currentInpaintTool = AstralCanvasView.InpaintTool.BRUSH
                     }
                 }
                 InpaintSelectionMode.LASSO -> {
                     if (isBaseToolEraser) {
                         canvasView.currentInpaintTool = AstralCanvasView.InpaintTool.LASSO_ERASER
                     } else {
                         canvasView.currentInpaintTool = AstralCanvasView.InpaintTool.LASSO
                     }
                 }
                 InpaintSelectionMode.MAGIC_WAND -> {
                     if (isBaseToolEraser) {
                         canvasView.currentInpaintTool = AstralCanvasView.InpaintTool.MAGIC_WAND_ERASER
                     } else {
                         canvasView.currentInpaintTool = AstralCanvasView.InpaintTool.MAGIC_WAND
                     }
                 }
                 InpaintSelectionMode.SMART_SELECT_TEXT -> {
                     canvasView.currentInpaintTool = AstralCanvasView.InpaintTool.SMART_SELECT_TEXT
                 }
             }
        }

        canvasView.onSmartSelectTextListener = { lassoPath ->
            detectSmartSelectedTextForInpaint(lassoPath)
        }

        btnBrushEraser.setOnClickListener {
             isBaseToolEraser = !isBaseToolEraser
             updateState()
        }

        btnLassoTouch.setOnClickListener {
             val isModelAvailable = bubbleProcessor.isModelAvailable()
             inpaintSelectionMode = when (inpaintSelectionMode) {
                 InpaintSelectionMode.TOUCH -> InpaintSelectionMode.LASSO
                 InpaintSelectionMode.LASSO -> InpaintSelectionMode.MAGIC_WAND
                 InpaintSelectionMode.MAGIC_WAND -> if (isModelAvailable) InpaintSelectionMode.SMART_SELECT_TEXT else InpaintSelectionMode.TOUCH
                 InpaintSelectionMode.SMART_SELECT_TEXT -> InpaintSelectionMode.TOUCH
             }
             updateState()
        }

        // Initial state sync and update
        val currentTool = canvasView.currentInpaintTool
        if (currentTool == AstralCanvasView.InpaintTool.ERASER ||
            currentTool == AstralCanvasView.InpaintTool.LASSO_ERASER ||
            currentTool == AstralCanvasView.InpaintTool.MAGIC_WAND_ERASER) {
            isBaseToolEraser = true
        }
        inpaintSelectionMode = when (currentTool) {
            AstralCanvasView.InpaintTool.LASSO, AstralCanvasView.InpaintTool.LASSO_ERASER -> InpaintSelectionMode.LASSO
            AstralCanvasView.InpaintTool.MAGIC_WAND, AstralCanvasView.InpaintTool.MAGIC_WAND_ERASER -> InpaintSelectionMode.MAGIC_WAND
            AstralCanvasView.InpaintTool.SMART_SELECT_TEXT -> if (bubbleProcessor.isModelAvailable()) InpaintSelectionMode.SMART_SELECT_TEXT else InpaintSelectionMode.TOUCH
            else -> InpaintSelectionMode.TOUCH
        }
        updateState()

        // --- Button 3: Expand Toggle ---
        val btnExpandToggle = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(16, 8, 16, 8)
            layoutParams = LinearLayout.LayoutParams(dpToPx(60), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val ivExpand = android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ic_inpaint_expand)
            setColorFilter(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appIconTint))
            layoutParams = LinearLayout.LayoutParams(dpToPx(24), dpToPx(24))
        }
        val tvExpandBtn = TextView(this).apply {
            text = "Expand"
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            textSize = 10f
            gravity = Gravity.CENTER
        }
        btnExpandToggle.addView(ivExpand)
        btnExpandToggle.addView(tvExpandBtn)

        fun updateExpandToggleVisual() {
            if (isExpandActive) {
                ivExpand.setColorFilter(Color.CYAN)
                tvExpandBtn.setTextColor(Color.CYAN)
                expandLayout.visibility = View.VISIBLE
            } else {
                ivExpand.setColorFilter(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appIconTint))
                tvExpandBtn.setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                expandLayout.visibility = View.GONE
            }
        }
        updateExpandToggleVisual()

        btnExpandToggle.setOnClickListener {
            isExpandActive = !isExpandActive
            if (isExpandActive) {
                if (savedExpandValue == 0) {
                    savedExpandValue = 5
                    sbExpand.progress = savedExpandValue + 40
                }
                tvExpand.text = if (savedExpandValue < 0) "Reduce" else "Expand"
                tvExpandValue.text = savedExpandValue.toString()
                canvasView.inpaintMaskExpand = savedExpandValue
            } else {
                canvasView.inpaintMaskExpand = 0
            }
            updateExpandToggleVisual()
        }

        btnContainer.addView(btnBrushEraser)
        btnContainer.addView(btnLassoTouch)
        btnContainer.addView(btnExpandToggle)

        toolbar.addView(btnContainer)

        binding.canvasContainer.addView(toolbar)
        inpaintToolbar = toolbar
    }

    private fun removeInpaintToolbar() {
        inpaintToolbar?.let {
            binding.canvasContainer.removeView(it)
            inpaintToolbar = null
        }
    }

    private fun togglePerspectiveMode(enabled: Boolean) {
        val layer = canvasView.getSelectedLayer() as? StylableLayer
        if (layer != null) {
            // "Menu Perspective ... ditekan"
            // The prompt implies it's a tool mode.

            // Only set layer.isPerspective = true when entering.
            // DO NOT set it to false on exit, to persist the effect.
            if (enabled) {
                layer.isWarp = true
                if (layer.warpMesh == null) {
                    initWarpMesh(layer as Layer, 1, 1)
                }
            }

            // Notify Canvas to show/hide tool handles
            canvasView.setPerspectiveMode(enabled)
            if (!enabled) {
                canvasView.setPerspectiveSkewMode(false)
            }
            canvasView.invalidate()
        }
    }

    // --- LAYERS MENU ---
    private fun showLayerMenu() {
        val popupView = layoutInflater.inflate(R.layout.popup_layers, null)
        val popupWidth = dpToPx(272)
        val recyclerView = popupView.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.recyclerLayers)
        recyclerView.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(this)
        // At most six rows fit in the panel; the remaining layers scroll inside the list.
        val rowHeightPx = dpToPx(LayerAdapter.ROW_HEIGHT_DP)
        fun applyListHeight() {
            val visibleRows = canvasView.buildLayerRows().size
                .coerceIn(1, LayerAdapter.MAX_VISIBLE_ROWS)
            val targetHeight = rowHeightPx * visibleRows
            if (recyclerView.layoutParams.height != targetHeight) {
                recyclerView.layoutParams = recyclerView.layoutParams.apply { height = targetHeight }
            }
        }
        applyListHeight()

        val popupWindow = android.widget.PopupWindow(
            popupView,
            popupWidth,
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        )
        popupWindow.elevation = 20f

        // The panel floats wherever the user drops it; dragging its header moves it and the
        // position is remembered for the next time the panel opens.
        val panelPrefs = getSharedPreferences("app_prefs", MODE_PRIVATE)
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        val insets = androidx.core.view.ViewCompat.getRootWindowInsets(binding.root)
        val topInset = insets?.getInsets(androidx.core.view.WindowInsetsCompat.Type.statusBars())?.top ?: 0
        val bottomInset = insets?.getInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
        val margin = dpToPx(4)
        val minX = margin
        val minY = topInset + margin
        popupView.measure(
            View.MeasureSpec.makeMeasureSpec(popupWidth, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val panelHeight = popupView.measuredHeight
        val maxX = (screenW - popupWidth - margin).coerceAtLeast(minX)
        val maxY = (screenH - bottomInset - panelHeight - margin).coerceAtLeast(minY)

        // First open: right-aligned under the layers button. Afterwards: the saved position.
        val anchorLocation = IntArray(2)
        binding.btnLayers.getLocationOnScreen(anchorLocation)
        val defaultX = (anchorLocation[0] + binding.btnLayers.width - popupWidth).coerceIn(minX, maxX)
        val defaultY = (anchorLocation[1] + binding.btnLayers.height + margin).coerceIn(minY, maxY)
        var panelX = panelPrefs.getInt("layer_panel_x", defaultX).coerceIn(minX, maxX)
        var panelY = panelPrefs.getInt("layer_panel_y", defaultY).coerceIn(minY, maxY)

        val dragHeader = popupView.findViewById<View>(R.id.layerPanelHeader)
        var dragStartRawX = 0f
        var dragStartRawY = 0f
        var dragStartPanelX = 0
        var dragStartPanelY = 0
        dragHeader.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    dragStartRawX = event.rawX
                    dragStartRawY = event.rawY
                    dragStartPanelX = panelX
                    dragStartPanelY = panelY
                    true
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    panelX = (dragStartPanelX + (event.rawX - dragStartRawX)).toInt().coerceIn(minX, maxX)
                    panelY = (dragStartPanelY + (event.rawY - dragStartRawY)).toInt().coerceIn(minY, maxY)
                    popupWindow.update(panelX, panelY, -1, -1)
                    true
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    panelPrefs.edit()
                        .putInt("layer_panel_x", panelX)
                        .putInt("layer_panel_y", panelY)
                        .apply()
                    true
                }
                else -> false
            }
        }
        popupWindow.showAtLocation(
            binding.root,
            android.view.Gravity.TOP or android.view.Gravity.START,
            panelX,
            panelY
        )

        // The row count and the multi-select bar change the panel height, so keep it on screen.
        fun syncPanelSize() {
            popupWindow.update()
            val contentHeight = popupView.height.takeIf { it > 0 } ?: popupView.measuredHeight
            val limitY = (screenH - bottomInset - contentHeight - margin).coerceAtLeast(minY)
            if (panelY > limitY) {
                panelY = limitY
                popupWindow.update(panelX, panelY, -1, -1)
            }
        }

        val btnToggleMulti = popupView.findViewById<TextView>(R.id.btnToggleMultiSelect)
        val multiActionBar = popupView.findViewById<View>(R.id.multiSelectActionBar)
        val tvSelectedCount = popupView.findViewById<TextView>(R.id.tvMultiSelectedCount)
        val btnMultiSelectAll = popupView.findViewById<android.widget.ImageView>(R.id.btnMultiSelectAll)
        val btnMultiUnselectAll = popupView.findViewById<android.widget.ImageView>(R.id.btnMultiUnselectAll)
        val btnMultiDeleteSelected = popupView.findViewById<android.widget.ImageView>(R.id.btnMultiDeleteSelected)

        var isMultiSelectMode = canvasView.isMultiSelectActive()

        fun refreshMultiSelectUi() {
            val selectedCount = canvasView.getSelectedLayers().size
            if (isMultiSelectMode || selectedCount > 1) {
                isMultiSelectMode = true
                multiActionBar.visibility = View.VISIBLE
                tvSelectedCount.text = "$selectedCount selected"
                btnMultiDeleteSelected.alpha = if (selectedCount > 0) 1f else 0.4f
                btnToggleMulti.setBackgroundColor(Color.parseColor("#4400BCD4"))
            } else {
                multiActionBar.visibility = View.GONE
                btnToggleMulti.setBackgroundColor(Color.parseColor("#33888888"))
            }
            // The panel hugs its content, so resizing is needed when the bar appears or goes away.
            syncPanelSize()
            showPropertiesMenu()
        }

        fun refreshRows() {
            (recyclerView.adapter as? LayerAdapter)?.refresh()
            applyListHeight()
            syncPanelSize()
        }

        var itemTouchHelper: androidx.recyclerview.widget.ItemTouchHelper? = null

        val adapter = LayerAdapter(
            rowsProvider = { canvasView.buildLayerRows() },
            layersProvider = { canvasView.getLayers() },
            onItemClick = { row ->
                val group = row.groupId
                if (row.isGroupHeader && group != null) {
                    // A folder behaves exactly like selecting all of its layers.
                    isMultiSelectMode = true
                    canvasView.selectLayerGroup(group)
                } else if (isMultiSelectMode) {
                    row.layer?.let { canvasView.toggleMultiSelectLayer(it) }
                } else {
                    row.layer?.let {
                        canvasView.selectLayer(it)
                        // Single selection: bring the selected layer into view
                        canvasView.scrollToLayer(it)
                    }
                }
                canvasView.invalidate()
                refreshMultiSelectUi()
            },
            onDeleteClick = { row ->
                val layerToDelete = row.layer
                if (layerToDelete != null) {
                    android.app.AlertDialog.Builder(this)
                        .setTitle("Delete Layer")
                        .setMessage("Are you sure you want to delete this layer?")
                        .setPositiveButton("Delete") { _, _ ->
                            canvasView.removeLayer(layerToDelete)
                            popupWindow.dismiss()
                            showLayerMenu()
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            },
            onDeleteGroup = { row ->
                val group = row.groupId
                if (group != null) {
                    android.app.AlertDialog.Builder(this)
                        .setTitle("Delete Folder")
                        .setMessage("Delete this folder and every layer inside it?")
                        .setPositiveButton("Delete") { _, _ ->
                            canvasView.selectLayerGroup(group)
                            canvasView.deleteSelectedLayers()
                            popupWindow.dismiss()
                            showLayerMenu()
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            },
            onToggleExpand = { row ->
                row.groupId?.let { canvasView.toggleGroupExpanded(it) }
                refreshRows()
            },
            onGroupVisibleToggle = { row ->
                row.groupId?.let { canvasView.setLayerGroupVisibility(it, !row.isGroupVisibleAll) }
                refreshRows()
                refreshMultiSelectUi()
            },
            onGroupLockToggle = { row ->
                row.groupId?.let { canvasView.setLayerGroupLocked(it, !row.isGroupLockedAll) }
                refreshRows()
                refreshMultiSelectUi()
            },
            onItemLongClick = { row ->
                isMultiSelectMode = true
                if (row.isGroupHeader) {
                    row.groupId?.let { canvasView.selectLayerGroup(it) }
                } else {
                    row.layer?.let { canvasView.toggleMultiSelectLayer(it) }
                }
                canvasView.invalidate()
                refreshMultiSelectUi()
            },
            onDragHandleTouch = { holder ->
                if (holder.adapterPosition != androidx.recyclerview.widget.RecyclerView.NO_POSITION) {
                    itemTouchHelper?.startDrag(holder)
                }
            }
        )
        recyclerView.adapter = adapter
        refreshMultiSelectUi()

        btnToggleMulti.setOnClickListener {
            isMultiSelectMode = !isMultiSelectMode
            if (!isMultiSelectMode) {
                canvasView.clearMultiSelection()
                adapter.refresh()
            }
            refreshMultiSelectUi()
        }

        btnMultiSelectAll.setOnClickListener {
            isMultiSelectMode = true
            canvasView.selectAllLayers()
            adapter.refresh()
            refreshMultiSelectUi()
        }

        btnMultiUnselectAll.setOnClickListener {
            canvasView.unselectAllLayers()
            adapter.refresh()
            refreshMultiSelectUi()
        }

        btnMultiDeleteSelected.setOnClickListener {
            val selected = canvasView.getSelectedLayers()
            if (selected.isEmpty()) return@setOnClickListener
            val count = selected.size
            android.app.AlertDialog.Builder(this)
                .setTitle("Delete Selected")
                .setMessage("Are you sure you want to delete $count selected ${if (count == 1) "layer" else "layers"}?")
                .setPositiveButton("Delete") { _, _ ->
                    canvasView.deleteSelectedLayers()
                    isMultiSelectMode = false
                    refreshRows()
                    refreshMultiSelectUi()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        // Drag preview: the rows stay in place while dragging and an animated line marks the
        // slot the layer will land in, instead of shifting the stack one row at a time.
        var dragFromRow = -1
        var dropRow = -1
        var isDraggingRow = false
        val dropPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2196F3")
        }
        val dropPulse = android.animation.ValueAnimator.ofFloat(0.4f, 1f).apply {
            duration = 600
            repeatCount = android.animation.ValueAnimator.INFINITE
            repeatMode = android.animation.ValueAnimator.REVERSE
        }
        val dropIndicator = object : androidx.recyclerview.widget.RecyclerView.ItemDecoration() {
            var visible = false
            var targetRow = -1

            override fun onDrawOver(
                c: android.graphics.Canvas,
                parent: androidx.recyclerview.widget.RecyclerView,
                state: androidx.recyclerview.widget.RecyclerView.State
            ) {
                if (!visible || targetRow < 0) return
                val child = parent.layoutManager?.findViewByPosition(targetRow) ?: return
                // Rows are listed top-most first, so a downward drag lands below its target row.
                val lineY = if (targetRow < dragFromRow) child.top.toFloat() else child.bottom.toFloat()
                val inset = dpToPx(6).toFloat()
                val halfLine = dpToPx(1).toFloat()
                dropPaint.alpha = (255 * (dropPulse.animatedValue as Float)).toInt()
                c.drawRoundRect(inset, lineY - halfLine, parent.width - inset, lineY + halfLine, halfLine, halfLine, dropPaint)
                c.drawCircle(inset + dpToPx(3), lineY, dpToPx(3).toFloat(), dropPaint)
                c.drawCircle(parent.width - inset - dpToPx(3), lineY, dpToPx(3).toFloat(), dropPaint)
            }
        }
        dropPulse.addUpdateListener { recyclerView.invalidate() }
        recyclerView.addItemDecoration(dropIndicator)

        // Drag and Drop
        val callback = object : androidx.recyclerview.widget.ItemTouchHelper.SimpleCallback(
            androidx.recyclerview.widget.ItemTouchHelper.UP or androidx.recyclerview.widget.ItemTouchHelper.DOWN, 0
        ) {
            // Long-press belongs to multi-select; dragging starts from the row's handle only.
            override fun isLongPressDragEnabled(): Boolean = false

            override fun onSelectedChanged(vh: androidx.recyclerview.widget.RecyclerView.ViewHolder?, actionState: Int) {
                super.onSelectedChanged(vh, actionState)
                if (actionState == androidx.recyclerview.widget.ItemTouchHelper.ACTION_STATE_DRAG) {
                    dragFromRow = vh?.adapterPosition ?: -1
                    dropRow = dragFromRow
                    dropIndicator.targetRow = dragFromRow
                    dropIndicator.visible = false
                    com.astral.typer.utils.UndoManager.saveState(canvasView.getLayers())
                    isDraggingRow = true
                    dropPulse.start()
                }
            }

            override fun onMove(rv: androidx.recyclerview.widget.RecyclerView, vh: androidx.recyclerview.widget.RecyclerView.ViewHolder, target: androidx.recyclerview.widget.RecyclerView.ViewHolder): Boolean {
                val to = target.adapterPosition
                if (to == androidx.recyclerview.widget.RecyclerView.NO_POSITION) return false
                // Do not reorder mid-drag: only move the preview line, so a drop applies one move.
                dropRow = to
                dropIndicator.targetRow = to
                dropIndicator.visible = to != dragFromRow
                rv.invalidate()
                return true
            }

            override fun clearView(rv: androidx.recyclerview.widget.RecyclerView, vh: androidx.recyclerview.widget.RecyclerView.ViewHolder) {
                super.clearView(rv, vh)
                dropIndicator.visible = false
                dropPulse.cancel()
                rv.invalidate()
                if (isDraggingRow) {
                    val from = dragFromRow
                    val to = dropRow
                    isDraggingRow = false
                    dragFromRow = -1
                    dropRow = -1
                    if (from >= 0 && to >= 0 && from != to && canvasView.moveLayerBlock(from, to)) {
                        // A folder moves its children too, so the whole row list is rebuilt.
                        adapter.refresh()
                    }
                }
            }

            override fun onSwiped(vh: androidx.recyclerview.widget.RecyclerView.ViewHolder, dir: Int) {}
        }
        itemTouchHelper = androidx.recyclerview.widget.ItemTouchHelper(callback)
        itemTouchHelper.attachToRecyclerView(recyclerView)
    }

    // --- STYLE MENU ---
    private fun applyStyleToLayer(layer: TextLayer, style: StyleManager.StyleModel) {
        com.astral.typer.utils.UndoManager.saveState(canvasView.getLayers())

        layer.color = style.color
        layer.fontSize = style.fontSize
        layer.fontPath = style.fontPath

        var fontResolved = false
        if (style.fontPath != null) {
            val found = FontManager.findMatchingFont(this, style.fontPath)

            if (found != null) {
                layer.typeface = found.typeface ?: Typeface.DEFAULT
                layer.fontPath = if (found.isCustom) found.path else found.name
                fontResolved = true
            }
        }

        if (!fontResolved) {
            layer.typeface = Typeface.DEFAULT
        }
        layer.opacity = style.opacity
        layer.shadowColor = style.shadowColor
        layer.shadowRadius = style.shadowRadius
        layer.shadowDx = style.shadowDx
        layer.shadowDy = style.shadowDy
        layer.isMotionShadow = style.isMotionShadow
        layer.motionShadowAngle = style.motionAngle
        layer.motionShadowDistance = style.motionDist
        layer.motionShadowDx = style.motionDx
        layer.motionShadowDy = style.motionDy
        layer.motionShadowThickness = style.motionThickness
        layer.motionShadowSmoothness = style.motionSmoothness
        layer.motionShadowKernelSize = style.motionKernelSize
        layer.shadowThickness = style.shadowThickness ?: 0f
        layer.isGradient = style.isGradient
        layer.gradientStartColor = style.gradientStart
        layer.gradientEndColor = style.gradientEnd
        layer.gradientAngle = style.gradientAngle
        layer.hasMiddleColor = style.hasMiddleColor
        layer.gradientMiddleColor = style.gradientMiddleColor
        layer.isGradientText = style.isGradientText
        layer.isGradientStroke1 = style.isGradientStroke1
        layer.isGradientStroke2 = style.isGradientStroke2
        layer.isGradientStroke3 = style.isGradientStroke3
        layer.isGradientShadow = style.isGradientShadow
        layer.strokeColor = style.strokeColor
        layer.strokeWidth = style.strokeWidth
        layer.doubleStrokeColor = style.doubleStrokeColor
        layer.doubleStrokeWidth = style.doubleStrokeWidth
        layer.tripleStrokeColor = style.tripleStrokeColor ?: Color.WHITE
        layer.tripleStrokeWidth = style.tripleStrokeWidth ?: 0f
        // Spacing
        layer.letterSpacing = style.letterSpacing
        layer.lineSpacing = style.lineSpacing
        layer.textWeight = style.textWeight

        layer.isPerspective = style.isPerspective
        layer.perspectivePoints = style.perspectivePoints?.clone()
        layer.isWarp = style.isWarp
        layer.warpRows = style.warpRows
        layer.warpCols = style.warpCols
        layer.warpMesh = style.warpMesh?.clone()
        if (layer.isWarp) {
            layer.updateDenseWarpMesh()
        }

        try { layer.currentEffect = TextEffectType.valueOf(style.currentEffect ?: "NONE") } catch (e: Exception) {}
        try { layer.secondaryEffect = TextEffectType.valueOf(style.secondaryEffect ?: "NONE") } catch (e: Exception) {}
        try { layer.tertiaryEffect = TextEffectType.valueOf(style.tertiaryEffect ?: "NONE") } catch (e: Exception) {}
        layer.wavyIntensity = style.wavyIntensity
        layer.wavyFrequency = style.wavyFrequency
        layer.fieryColor = style.fieryColor
        layer.fieryIntensity = style.fieryIntensity
        layer.neonRadius = style.neonRadius
        layer.neonColor = style.neonColor
        layer.neonAlpha = style.neonAlpha
        layer.neonInnerStrength = style.neonInnerStrength
        layer.neonOuterStrength = style.neonOuterStrength
        layer.neonKnockout = style.neonKnockout
        layer.neonQuality = style.neonQuality

        // Text Tail properties
        layer.tailLength = style.tailLength ?: 0f
        layer.tailWavyIntensity = style.tailWavyIntensity ?: 0f
        layer.tailAngle = style.tailAngle ?: 0f
        layer.tailArrowPoint = style.tailArrowPoint ?: false

        // Formatting & caseType assignment
        layer.caseType = style.caseType ?: "NORMAL"
        style.transformTypes?.let { layer.transformTypes = it.toMutableSet() }
        style.transformSizeMultiplier?.let { layer.transformSizeMultiplier = it }
        style.transformAngleMultiplier?.let { layer.transformAngleMultiplier = it }
        style.transformDotsMultiplier?.let { layer.transformDotsMultiplier = it }
        style.flagIntensity?.let { layer.flagIntensity = it }
        layer.isBold = style.isBold
        layer.isItalic = style.isItalic
        layer.isUnderline = style.isUnderline
        layer.isStrikethrough = style.isStrike

        if (style.textAlign >= 0 && style.textAlign < Layout.Alignment.values().size) {
            layer.textAlign = Layout.Alignment.values()[style.textAlign]
        }
        layer.isJustified = style.isJustified

        // Transform case once
        val currentStr = layer.text.toString()
        val transformedStr = when (layer.caseType) {
            "UPPERCASE" -> currentStr.uppercase()
            "LOWERCASE" -> currentStr.lowercase()
            "CAPITALIZE" -> {
                currentStr.split(" ").joinToString(" ") {
                    it.replaceFirstChar { char -> char.uppercase() }
                }
            }
            else -> currentStr
        }

        // Apply formatting spans from style
        val text = if (transformedStr != currentStr) {
            SpannableStringBuilder(transformedStr)
        } else {
            layer.text
        }

        // Remove existing formatting spans
        val existingStyle = text.getSpans(0, text.length, StyleSpan::class.java)
        for (s in existingStyle) text.removeSpan(s)
        val existingUnder = text.getSpans(0, text.length, UnderlineSpan::class.java)
        for (s in existingUnder) text.removeSpan(s)
        val existingStrike = text.getSpans(0, text.length, StrikethroughSpan::class.java)
        for (s in existingStrike) text.removeSpan(s)

        // Apply new spans to the WHOLE text
        if (style.isBold) text.setSpan(StyleSpan(Typeface.BOLD), 0, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (style.isItalic) text.setSpan(StyleSpan(Typeface.ITALIC), 0, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (style.isUnderline) text.setSpan(UnderlineSpan(), 0, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (style.isStrike) text.setSpan(StrikethroughSpan(), 0, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)

        layer.text = text
        layerAppliedStyleMap[layer] = style
        canvasView.invalidate()
    }

    private fun isStyleMatchingLayer(style: StyleManager.StyleModel, layer: TextLayer): Boolean {
        if (style.color != layer.color ||
            style.fontSize != layer.fontSize ||
            style.fontPath != layer.fontPath ||
            style.opacity != layer.opacity ||
            style.strokeColor != layer.strokeColor ||
            style.strokeWidth != layer.strokeWidth ||
            style.doubleStrokeColor != layer.doubleStrokeColor ||
            style.doubleStrokeWidth != layer.doubleStrokeWidth ||
            (style.tripleStrokeColor ?: Color.WHITE) != layer.tripleStrokeColor ||
            (style.tripleStrokeWidth ?: 0f) != layer.tripleStrokeWidth ||
            style.isGradient != layer.isGradient ||
            style.shadowColor != layer.shadowColor ||
            style.shadowRadius != layer.shadowRadius ||
            style.shadowDx != layer.shadowDx ||
            style.shadowDy != layer.shadowDy ||
            (style.shadowThickness ?: 0f) != layer.shadowThickness ||
            style.isMotionShadow != layer.isMotionShadow ||
            (style.currentEffect ?: "NONE") != layer.currentEffect.name ||
            (style.secondaryEffect ?: "NONE") != layer.secondaryEffect.name ||
            (style.tertiaryEffect ?: "NONE") != layer.tertiaryEffect.name ||
            style.isBold != layer.isBold ||
            style.isItalic != layer.isItalic ||
            style.isUnderline != layer.isUnderline ||
            style.isStrike != layer.isStrikethrough ||
            style.letterSpacing != layer.letterSpacing ||
            style.lineSpacing != layer.lineSpacing ||
            style.textWeight != layer.textWeight
        ) {
            return false
        }
        if (style.isGradient) {
            if (style.gradientStart != layer.gradientStartColor ||
                style.gradientEnd != layer.gradientEndColor ||
                style.gradientAngle != layer.gradientAngle ||
                style.hasMiddleColor != layer.hasMiddleColor ||
                (style.hasMiddleColor && style.gradientMiddleColor != layer.gradientMiddleColor) ||
                style.isGradientText != layer.isGradientText ||
                style.isGradientStroke1 != layer.isGradientStroke1 ||
                style.isGradientStroke2 != layer.isGradientStroke2 ||
                style.isGradientStroke3 != layer.isGradientStroke3 ||
                style.isGradientShadow != layer.isGradientShadow
            ) {
                return false
            }
        }
        if (style.isMotionShadow) {
            if (style.motionDist != layer.motionShadowDistance ||
                style.motionAngle != layer.motionShadowAngle ||
                style.motionThickness != layer.motionShadowThickness
            ) {
                return false
            }
        }
        return true
    }

    private fun showStyleMenu(
        preserveScrollState: android.os.Parcelable? = null,
        preferredStyle: StyleManager.StyleModel? = null
    ) {
        val container = prepareContainer()
        val layer = canvasView.getSelectedLayer() as? TextLayer

        // Unified Horizontal Control & Folder Bar
        val folders = StyleManager.getFolders()
        val topScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(dpToPx(12), dpToPx(8), dpToPx(12), dpToPx(6))
            }
        }
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topScroll.addView(topRow)
        container.addView(topScroll)

        // Helper to create themed chips
        fun createFolderChip(
            title: String,
            isSelected: Boolean,
            isActionBtn: Boolean = false,
            actionBgColor: Int? = null,
            onClick: () -> Unit,
            onLongClick: (() -> Unit)? = null
        ): TextView {
            return TextView(this).apply {
                text = title
                setPadding(dpToPx(12), dpToPx(6), dpToPx(12), dpToPx(6))
                textSize = 12.5f
                val activeBgColor = actionBgColor ?: com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor)
                val activeTextColor = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary)
                val inactiveBgColor = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appSurfaceColor)
                val borderColor = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor)

                setTextColor(activeTextColor)
                background = GradientDrawable().apply {
                    setColor(if (isSelected || isActionBtn) activeBgColor else inactiveBgColor)
                    setStroke(dpToPx(1), if (isSelected || isActionBtn) activeTextColor else borderColor)
                    cornerRadius = dpToPx(16).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(0, 0, dpToPx(6), 0)
                }
                setOnClickListener { onClick() }
                if (onLongClick != null) {
                    setOnLongClickListener {
                        onLongClick()
                        true
                    }
                }
            }
        }

        // 1. Action: Save Style (if layer selected)
        if (layer != null) {
            topRow.addView(createFolderChip("+ Save", isSelected = false, isActionBtn = true, onClick = {
                saveCurrentStyle(layer)
            }))
        }

        // 2. Action: Rearrange / Done
        topRow.addView(createFolderChip(
            title = if (isStyleRearrangeMode) "Done" else "Rearrange",
            isSelected = isStyleRearrangeMode,
            isActionBtn = isStyleRearrangeMode,
            actionBgColor = if (isStyleRearrangeMode) 0xFF4CAF50.toInt() else null,
            onClick = {
                isStyleRearrangeMode = !isStyleRearrangeMode
                showStyleMenu()
            }
        ))

        // "All" chip
        topRow.addView(createFolderChip("All", selectedStyleFolderId == "ALL", onClick = {
            selectedStyleFolderId = "ALL"
            showStyleMenu()
        }))

        // "Unassigned" chip
        topRow.addView(createFolderChip("Unassigned", selectedStyleFolderId == "UNASSIGNED", onClick = {
            selectedStyleFolderId = "UNASSIGNED"
            showStyleMenu()
        }))

        // Folder Chips
        folders.forEach { folder ->
            val chip = createFolderChip(folder.name, selectedStyleFolderId == folder.id, onClick = {
                selectedStyleFolderId = folder.id
                showStyleMenu()
            }, onLongClick = {
                val popup = androidx.appcompat.widget.PopupMenu(this, topRow)
                popup.menu.add("Rename Folder")
                popup.menu.add("Delete Folder")
                popup.setOnMenuItemClickListener { menuItem ->
                    when (menuItem.title) {
                        "Rename Folder" -> {
                            val input = EditText(this)
                            input.setText(folder.name)
                            android.app.AlertDialog.Builder(this)
                                .setTitle("Rename Folder")
                                .setView(input)
                                .setPositiveButton("OK") { _, _ ->
                                    val newName = input.text.toString().trim()
                                    if (newName.isNotBlank()) {
                                        StyleManager.renameFolder(this, folder.id, newName)
                                        showStyleMenu()
                                    }
                                }
                                .setNegativeButton("Cancel", null)
                                .show()
                            true
                        }
                        "Delete Folder" -> {
                            android.app.AlertDialog.Builder(this)
                                .setTitle("Delete Folder")
                                .setMessage("Are you sure you want to delete folder '${folder.name}'? Styles inside will become Unassigned.")
                                .setPositiveButton("Delete") { _, _ ->
                                    if (selectedStyleFolderId == folder.id) {
                                        selectedStyleFolderId = "ALL"
                                    }
                                    StyleManager.deleteFolder(this, folder.id)
                                    showStyleMenu()
                                }
                                .setNegativeButton("Cancel", null)
                                .show()
                            true
                        }
                        else -> false
                    }
                }
                popup.show()
            })
            topRow.addView(chip)
        }

        // "+ Add Folder" button chip
        val btnAddFolder = createFolderChip("+ Folder", false, onClick = {
            val input = EditText(this).apply { hint = "Folder Name" }
            android.app.AlertDialog.Builder(this)
                .setTitle("New Folder")
                .setView(input)
                .setPositiveButton("Create") { _, _ ->
                    val folderName = input.text.toString().trim()
                    if (folderName.isNotBlank()) {
                        val newFolder = StyleManager.addFolder(this, folderName)
                        selectedStyleFolderId = newFolder.id
                        showStyleMenu()
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        })
        topRow.addView(btnAddFolder)

        val savedAll = com.astral.typer.utils.StyleManager.getSavedStyles()
        val filteredStyles = (when (selectedStyleFolderId) {
            "ALL" -> savedAll
            "UNASSIGNED" -> savedAll.filter { it.getStyleFolderIds().isEmpty() }
            else -> savedAll.filter { it.getStyleFolderIds().contains(selectedStyleFolderId) }
        }).toMutableList()

        if (filteredStyles.isEmpty()) {
            container.addView(TextView(this).apply {
                text = if (savedAll.isEmpty()) "No Saved Styles" else "No Styles in this folder"
                setTextColor(Color.GRAY)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                )
            })
        } else {
            val recyclerView = androidx.recyclerview.widget.RecyclerView(this).apply {
                val styleGridColumns = getSharedPreferences("settings_prefs", MODE_PRIVATE).getInt("style_grid_columns", 3)
                layoutManager = androidx.recyclerview.widget.GridLayoutManager(this@EditorActivity, styleGridColumns)
                setPadding(dpToPx(4), dpToPx(4), dpToPx(4), dpToPx(4))
                clipToPadding = false
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                )
            }
            container.addView(recyclerView)

            val activeStyleIndex = if (layer != null) {
                val preferredIndex = if (preferredStyle != null) {
                    filteredStyles.indexOfFirst { it === preferredStyle }.takeIf { it != -1 }
                        ?: filteredStyles.indexOf(preferredStyle)
                } else -1

                if (preferredIndex != -1) {
                    preferredIndex
                } else {
                    val rememberedStyle = layerAppliedStyleMap[layer]
                    val rememberedIndex = if (rememberedStyle != null && isStyleMatchingLayer(rememberedStyle, layer)) {
                        filteredStyles.indexOfFirst { it === rememberedStyle }.takeIf { it != -1 }
                            ?: filteredStyles.indexOf(rememberedStyle)
                    } else -1

                    if (rememberedIndex != -1) {
                        rememberedIndex
                    } else {
                        filteredStyles.indexOfFirst { style -> isStyleMatchingLayer(style, layer) }
                    }
                }
            } else -1

            val adapter = StyleAdapter(this, lifecycleScope, filteredStyles, activeStyleIndex,
                onApply = { style ->
                    if (!isStyleRearrangeMode && layer != null) {
                        val scrollState = recyclerView.layoutManager?.onSaveInstanceState()
                        applyStyleToLayer(layer, style)
                        Toast.makeText(this, "Style Applied", Toast.LENGTH_SHORT).show()
                        showStyleMenu(preserveScrollState = scrollState, preferredStyle = style)
                    }
                },
                onLongClick = { view, _, style ->
                    if (!isStyleRearrangeMode) {
                        val popup = androidx.appcompat.widget.PopupMenu(this, view)
                        popup.menu.add("Move to Folder")
                        popup.menu.add("Rename")
                        popup.menu.add("Delete")
                        popup.setOnMenuItemClickListener { item ->
                            when(item.title) {
                                "Move to Folder" -> {
                                    val currentFolders = StyleManager.getFolders()
                                    if (currentFolders.isEmpty()) {
                                        Toast.makeText(this, "No folders created yet", Toast.LENGTH_SHORT).show()
                                    } else {
                                        val folderNames = currentFolders.map { it.name }.toTypedArray()
                                        val currentAssignedIds = style.getStyleFolderIds().toSet()
                                        val checkedItems = BooleanArray(currentFolders.size) { i ->
                                            currentAssignedIds.contains(currentFolders[i].id)
                                        }

                                        android.app.AlertDialog.Builder(this)
                                            .setTitle("Move to Folder")
                                            .setMultiChoiceItems(folderNames, checkedItems) { _, which, isChecked ->
                                                checkedItems[which] = isChecked
                                            }
                                            .setPositiveButton("OK") { _, _ ->
                                                val selectedFolderIds = mutableListOf<String>()
                                                for (i in currentFolders.indices) {
                                                    if (checkedItems[i]) {
                                                        selectedFolderIds.add(currentFolders[i].id)
                                                    }
                                                }
                                                StyleManager.assignStyleToFoldersByStyle(this, style, selectedFolderIds)
                                                showStyleMenu()
                                            }
                                            .setNegativeButton("Cancel", null)
                                            .show()
                                    }
                                    true
                                }
                                "Rename" -> {
                                    val input = EditText(this)
                                    input.setText(style.name ?: "")
                                    android.app.AlertDialog.Builder(this)
                                        .setTitle("Rename Style")
                                        .setView(input)
                                        .setPositiveButton("OK") { _, _ ->
                                            val newName = input.text.toString()
                                            if (newName.isNotBlank()) {
                                                StyleManager.renameStyleByModel(this, style, newName)
                                                showStyleMenu() // Refresh
                                            }
                                        }
                                        .setNegativeButton("Cancel", null)
                                        .show()
                                    true
                                }
                                "Delete" -> {
                                    StyleManager.deleteStyleByModel(this, style)
                                    showStyleMenu() // Refresh
                                    true
                                }
                                else -> false
                            }
                        }
                        popup.show()
                    }
                }
            ).apply {
                isRearrangeMode = this@EditorActivity.isStyleRearrangeMode
            }
            recyclerView.adapter = adapter

            if (preserveScrollState != null) {
                recyclerView.post {
                    recyclerView.layoutManager?.onRestoreInstanceState(preserveScrollState)
                }
            } else if (activeStyleIndex != -1) {
                recyclerView.post {
                    recyclerView.scrollToPosition(activeStyleIndex)
                }
            }

            if (isStyleRearrangeMode) {
                val itemTouchHelper = androidx.recyclerview.widget.ItemTouchHelper(object : androidx.recyclerview.widget.ItemTouchHelper.SimpleCallback(
                    androidx.recyclerview.widget.ItemTouchHelper.UP or androidx.recyclerview.widget.ItemTouchHelper.DOWN or androidx.recyclerview.widget.ItemTouchHelper.LEFT or androidx.recyclerview.widget.ItemTouchHelper.RIGHT,
                    0
                ) {
                    override fun onMove(
                        rv: androidx.recyclerview.widget.RecyclerView,
                        viewHolder: androidx.recyclerview.widget.RecyclerView.ViewHolder,
                        target: androidx.recyclerview.widget.RecyclerView.ViewHolder
                    ): Boolean {
                        val fromPos = viewHolder.adapterPosition
                        val toPos = target.adapterPosition
                        if (fromPos == androidx.recyclerview.widget.RecyclerView.NO_POSITION || toPos == androidx.recyclerview.widget.RecyclerView.NO_POSITION) {
                            return false
                        }
                        val fromStyle = filteredStyles.getOrNull(fromPos)
                        val toStyle = filteredStyles.getOrNull(toPos)
                        val allStyles = com.astral.typer.utils.StyleManager.getSavedStyles()
                        if (fromStyle != null && toStyle != null) {
                            val globalFromIndex = allStyles.indexOf(fromStyle)
                            val globalToIndex = allStyles.indexOf(toStyle)
                            if (globalFromIndex != -1 && globalToIndex != -1) {
                                com.astral.typer.utils.StyleManager.moveStyle(this@EditorActivity, globalFromIndex, globalToIndex)
                                val movedStyle = filteredStyles.removeAt(fromPos)
                                filteredStyles.add(toPos, movedStyle)
                                rv.adapter?.notifyItemMoved(fromPos, toPos)
                                return true
                            }
                        }
                        return false
                    }

                    override fun onSwiped(viewHolder: androidx.recyclerview.widget.RecyclerView.ViewHolder, direction: Int) {}
                })
                itemTouchHelper.attachToRecyclerView(recyclerView)
            }
        }
    }

    private fun showInsertMenu() {
        if (canvasView.isCutCanvasMode) return
        binding.bottomMenuContainer.visibility = View.VISIBLE
        binding.menuInsert.visibility = View.VISIBLE
        binding.menuProperties.visibility = View.GONE
    }

    private fun showShapePicker() {
        val dialog = android.app.AlertDialog.Builder(this)
        dialog.setTitle("Pick a Shape")

        val shapes = assets.list("shapes")?.filter { it.endsWith(".svg") } ?: emptyList()
        if (shapes.isEmpty()) {
            Toast.makeText(this, "No shapes found", Toast.LENGTH_SHORT).show()
            return
        }

        val grid = androidx.recyclerview.widget.RecyclerView(this).apply {
            layoutManager = androidx.recyclerview.widget.GridLayoutManager(this@EditorActivity, 3)
            setPadding(16, 16, 16, 16)
        }

        val alertDialog = dialog.setView(grid).create()

        grid.adapter = object : androidx.recyclerview.widget.RecyclerView.Adapter<androidx.recyclerview.widget.RecyclerView.ViewHolder>() {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): androidx.recyclerview.widget.RecyclerView.ViewHolder {
                val iv = android.widget.ImageView(this@EditorActivity).apply {
                    layoutParams = ViewGroup.LayoutParams(dpToPx(80), dpToPx(80))
                    setPadding(16, 16, 16, 16)
                    scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                }
                return object : androidx.recyclerview.widget.RecyclerView.ViewHolder(iv) {}
            }
            override fun onBindViewHolder(holder: androidx.recyclerview.widget.RecyclerView.ViewHolder, position: Int) {
                val shape = shapes[position]
                val iv = holder.itemView as android.widget.ImageView
                try {
                    val stream = assets.open("shapes/$shape")
                    val svg = com.caverock.androidsvg.SVG.getFromInputStream(stream)
                    stream.close()
                    val bmp = android.graphics.Bitmap.createBitmap(dpToPx(80), dpToPx(80), android.graphics.Bitmap.Config.ARGB_8888)
                    val canvas = android.graphics.Canvas(bmp)
                    svg.renderToCanvas(canvas)
                    iv.setImageBitmap(bmp)
                } catch(e: Exception) {}
                iv.setOnClickListener {
                    canvasView.addShapeLayer("shapes/$shape")
                    alertDialog.dismiss()
                }
            }
            override fun getItemCount() = shapes.size
        }

        alertDialog.show()
    }

    private fun showPropertiesMenu() {
        if (canvasView.isCutCanvasMode) return
        binding.bottomMenuContainer.visibility = View.VISIBLE
        binding.menuInsert.visibility = View.GONE
        binding.menuProperties.visibility = View.VISIBLE

        val layer = canvasView.getSelectedLayer()
        if (layer is com.astral.typer.models.BrushLayer) {
            binding.btnPropQuickEdit.visibility = View.GONE
            binding.btnPropStyle.visibility = View.GONE
            binding.btnPropFont.visibility = View.GONE
            binding.btnPropFormat.visibility = View.GONE
            binding.btnPropSpacing.visibility = View.GONE
            binding.btnPropDoubleStroke.visibility = View.GONE
            binding.btnPropEffect.visibility = View.GONE
            binding.btnPropTexture.visibility = View.GONE
            binding.btnPropOpacity.visibility = View.GONE
            binding.btnPropPerspective.visibility = View.GONE
            binding.btnPropWarp.visibility = View.GONE
            binding.btnPropPuppetWarp.visibility = View.GONE

            binding.btnPropBrush.visibility = View.VISIBLE
            binding.btnPropColor.visibility = View.VISIBLE
            binding.btnPropErase.visibility = View.VISIBLE
            binding.btnPropGradation.visibility = View.VISIBLE
        } else if (layer is ImageLayer) {
            // Task: Saat layer berupa ImageLayer, buat agar dia bisa melakukan operasi 'Opacity', 'Erase', 'Perspective', dan 'Warp'.
            // Selain itu (Quick edit, style, font, dan lain-lain) buat menjadi hidden
            binding.btnPropQuickEdit.visibility = View.GONE
            binding.btnPropStyle.visibility = View.GONE
            binding.btnPropFont.visibility = View.GONE
            binding.btnPropFormat.visibility = View.GONE
            binding.btnPropColor.visibility = View.GONE
            binding.btnPropSpacing.visibility = View.GONE
            binding.btnPropStroke.visibility = View.GONE
            binding.btnPropDoubleStroke.visibility = View.GONE
            binding.btnPropShadow.visibility = View.GONE
            binding.btnPropGradation.visibility = View.GONE
            binding.btnPropEffect.visibility = View.GONE
            binding.btnPropTexture.visibility = View.GONE

            binding.btnPropOpacity.visibility = View.VISIBLE
            binding.btnPropErase.visibility = View.VISIBLE
            binding.btnPropPerspective.visibility = View.VISIBLE
            binding.btnPropWarp.visibility = View.VISIBLE
            binding.btnPropPuppetWarp.visibility = View.GONE
            binding.btnPropBrush.visibility = View.GONE
        } else if (layer is ShapeLayer) {
            binding.btnPropQuickEdit.visibility = View.GONE
            binding.btnPropStyle.visibility = View.GONE
            binding.btnPropFont.visibility = View.GONE
            binding.btnPropFormat.visibility = View.GONE
            binding.btnPropSpacing.visibility = View.GONE

            // Ensure others are visible
            binding.btnPropColor.visibility = View.VISIBLE
            binding.btnPropStroke.visibility = View.VISIBLE
            binding.btnPropDoubleStroke.visibility = View.GONE
            binding.btnPropShadow.visibility = View.VISIBLE
            binding.btnPropGradation.visibility = View.VISIBLE
            binding.btnPropEffect.visibility = View.VISIBLE
            binding.btnPropTexture.visibility = View.VISIBLE
            binding.btnPropOpacity.visibility = View.VISIBLE
            binding.btnPropErase.visibility = View.VISIBLE
            binding.btnPropPerspective.visibility = View.VISIBLE
            binding.btnPropWarp.visibility = View.VISIBLE
            binding.btnPropPuppetWarp.visibility = View.GONE
            binding.btnPropBrush.visibility = View.GONE
        } else {
            binding.btnPropQuickEdit.visibility = View.VISIBLE
            binding.btnPropStyle.visibility = View.VISIBLE
            binding.btnPropFont.visibility = View.VISIBLE
            binding.btnPropFormat.visibility = View.VISIBLE
            binding.btnPropColor.visibility = View.VISIBLE
            binding.btnPropSpacing.visibility = View.VISIBLE
            binding.btnPropStroke.visibility = View.VISIBLE
            binding.btnPropDoubleStroke.visibility = View.GONE
            binding.btnPropShadow.visibility = View.VISIBLE
            binding.btnPropGradation.visibility = View.VISIBLE
            binding.btnPropEffect.visibility = View.VISIBLE
            binding.btnPropTexture.visibility = View.VISIBLE
            binding.btnPropOpacity.visibility = View.VISIBLE
            binding.btnPropErase.visibility = View.VISIBLE
            binding.btnPropPerspective.visibility = View.VISIBLE
            binding.btnPropWarp.visibility = View.VISIBLE
            binding.btnPropPuppetWarp.visibility = View.VISIBLE
            binding.btnPropBrush.visibility = View.GONE
        }

        binding.btnPropPuppetWarp.visibility = if (layer is TextLayer && !canvasView.isMultiSelectActive()) View.VISIBLE else View.GONE

        if (canvasView.isMultiSelectActive()) {
            binding.btnPropQuickEdit.visibility = View.GONE
            // A selected inpaint mask folder is only a stack of mask images, so erasing them
            // stays available next to Opacity.
            val onlyInpaintMasks = canvasView.getSelectedLayers().let { selected ->
                selected.isNotEmpty() && selected.all { it is ImageLayer && it.name == "Inpaint Mask" }
            }
            binding.btnPropErase.visibility = if (onlyInpaintMasks) View.VISIBLE else View.GONE
            binding.btnPropWarp.visibility = View.GONE
            binding.btnPropPuppetWarp.visibility = View.GONE
            binding.btnPropPerspective.visibility = View.GONE
            binding.btnPropTexture.visibility = View.GONE
            binding.btnCut.visibility = View.GONE
        }

        val propInnerLayout = binding.menuProperties.getChildAt(0) as? LinearLayout
        if (layer is com.astral.typer.models.BrushLayer || layer is ImageLayer) {
            binding.menuProperties.isFillViewport = true
            propInnerLayout?.layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            for (i in 0 until (propInnerLayout?.childCount ?: 0)) {
                val child = propInnerLayout?.getChildAt(i)
                child?.layoutParams = LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f
                )
            }
        } else {
            binding.menuProperties.isFillViewport = false
            propInnerLayout?.layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            for (i in 0 until (propInnerLayout?.childCount ?: 0)) {
                val child = propInnerLayout?.getChildAt(i)
                child?.layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    0f
                )
            }
        }
        updateBottomMenuHighlight()
    }

    private fun updateBottomMenuHighlight() {
        if (!::binding.isInitialized) return
        val iconTintDefault = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this, R.attr.appIconTint)
        val textColorDefault = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this, R.attr.appTextColorPrimary)
        val activeColor = Color.parseColor("#00BCD4")

        val menuButtons = listOf(
            "QUICK_EDIT" to binding.btnPropQuickEdit,
            "STYLE" to binding.btnPropStyle,
            "FONT" to binding.btnPropFont,
            "FORMAT" to binding.btnPropFormat,
            "COLOR" to binding.btnPropColor,
            "SPACING" to binding.btnPropSpacing,
            "STROKE" to binding.btnPropStroke,
            "SHADOW" to binding.btnPropShadow,
            "GRADATION" to binding.btnPropGradation,
            "EFFECT" to binding.btnPropEffect,
            "TEXTURE" to binding.btnPropTexture,
            "OPACITY" to binding.btnPropOpacity,
            "ERASE" to binding.btnPropErase,
            "PERSPECTIVE" to binding.btnPropPerspective,
            "WARP" to binding.btnPropWarp,
            "PUPPET_WARP" to binding.btnPropPuppetWarp,
            "BRUSH" to binding.btnPropBrush
        )

        val selectableTypedValue = android.util.TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, selectableTypedValue, true)

        for ((key, container) in menuButtons) {
            val isActive = currentMenuType == key
            if (isActive) {
                container.background = GradientDrawable().apply {
                    setColor(Color.parseColor("#3300BCD4"))
                    setStroke(dpToPx(1), Color.parseColor("#8800BCD4"))
                    cornerRadius = dpToPx(8).toFloat()
                }
            } else {
                container.setBackgroundResource(selectableTypedValue.resourceId)
            }
            for (i in 0 until container.childCount) {
                when (val child = container.getChildAt(i)) {
                    is android.widget.ImageView -> {
                        child.setColorFilter(if (isActive) activeColor else iconTintDefault, android.graphics.PorterDuff.Mode.SRC_IN)
                    }
                    is TextView -> {
                        child.setTextColor(if (isActive) activeColor else textColorDefault)
                    }
                }
            }
        }
    }

    private fun dpToPx(dp: Int): Int {
        return (dp * resources.displayMetrics.density).toInt()
    }

    private fun prepareContainer(): LinearLayout {
        binding.propertyDetailContainer.visibility = View.VISIBLE
        binding.propertyDetailContainer.removeAllViews()

        val settingsPrefs = getSharedPreferences("settings_prefs", MODE_PRIVATE)
        val menuHeightDp = settingsPrefs.getInt("bottom_menu_height", MENU_HEIGHT_DP)

        // Enforce Height
        val params = binding.propertyDetailContainer.layoutParams
        params.height = dpToPx(menuHeightDp)
        binding.propertyDetailContainer.layoutParams = params

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        binding.propertyDetailContainer.addView(container)
        return container
    }

    private fun hidePropertyDetail() {
        binding.propertyDetailContainer.visibility = View.GONE
        activeEditText = null
        isFontPickerVisible = false

        // Allow deselection again
        canvasView.preventDeselection = false

        // If exiting perspective menu, ensure mode is off
        if (currentMenuType == "PERSPECTIVE") {
            togglePerspectiveMode(false)
        }
        if (currentMenuType == "WARP") {
            toggleWarpMode(false)
        }
        if (currentMenuType == "PUPPET_WARP") {
            togglePuppetWarpMode(false)
        }
        if (currentMenuType == "ERASE") {
            canvasView.setEraseLayerMode(false)
        }
        if (currentMenuType == "GRADATION") {
            canvasView.setGradationMode(false)
        }

        if (currentMenuType == "TYPER") {
            exitTyperMode()
        }

        currentMenuType = null
    }

    private fun toggleMenu(type: String, showAction: () -> Unit) {
        if (currentMenuType == type && binding.propertyDetailContainer.visibility == View.VISIBLE) {
            hidePropertyDetail()
        } else {
            // Switching menus
            if (currentMenuType == "TYPER" && type != "TYPER") {
                toggleTyperMode()
            }
            if (currentMenuType == "PERSPECTIVE" && type != "PERSPECTIVE") {
                togglePerspectiveMode(false)
            }
            if (currentMenuType == "WARP" && type != "WARP") {
                toggleWarpMode(false)
            }
            if (currentMenuType == "PUPPET_WARP" && type != "PUPPET_WARP") {
                togglePuppetWarpMode(false)
            }
            if (currentMenuType == "ERASE" && type != "ERASE") {
                canvasView.setEraseLayerMode(false)
            }
            if (currentMenuType == "GRADATION" && type != "GRADATION") {
                canvasView.setGradationMode(false)
            }
            // Enable prevent deselection for property menus
            if (type != "QUICK_EDIT") {
                canvasView.preventDeselection = true
            }
            showAction()
            currentMenuType = type
        }
    }

    private var isTyperModeActive = false
    private var lastTyperClickTime = 0L

    private fun toggleTyperMode() {
        val now = System.currentTimeMillis()
        if (now - lastTyperClickTime < 500) return
        lastTyperClickTime = now

        if (isTyperModeActive) {
            exitTyperMode()
        } else {
            enterTyperMode()
        }
    }

    private fun enterTyperMode() {
        if (isTyperModeActive) return
        isTyperModeActive = true

        // Enter Typer Mode
        canvasView.setTyperMode(true)
        binding.bottomMenuContainer.visibility = View.GONE
        hidePropertyDetail()
        showTyperMenu()
        currentMenuType = "TYPER"
        // Highlight icon
        binding.btnTopTyper.setColorFilter(Color.CYAN)
    }

    // --- TYPER MENU ---
    private fun showTyperMenu() {
        if (typerPopup != null && typerPopup!!.isShowing) return

        val popupView = layoutInflater.inflate(R.layout.popup_typer, null)
        // Focusable = false to allow interaction with canvas (outside touches pass through)
        typerPopup = android.widget.PopupWindow(popupView, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, false)
        typerPopup?.elevation = 20f
        // Prevent dismissal on outside touch, but we need to manage focus manually for typing
        typerPopup?.isOutsideTouchable = false
        // Using ColorDrawable fixes issues with Context Menu not showing (Paste).
        // Also helps with robust touch handling.
        typerPopup?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        typerPopup?.inputMethodMode = android.widget.PopupWindow.INPUT_METHOD_NEEDED
        typerPopup?.softInputMode = android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        typerPopup?.isClippingEnabled = false

        // Prevent dismissal when touching outside (especially when focusable is true)
        typerPopup?.setTouchInterceptor { _, event ->
            if (event.action == android.view.MotionEvent.ACTION_OUTSIDE) {
                // Consume outside touch to prevent dismissal
                true
            } else {
                false
            }
        }

        // Show Popup at Bottom
        typerPopup?.showAtLocation(binding.root, Gravity.BOTTOM, 0, 0)

        val btnImport = popupView.findViewById<android.widget.Button>(R.id.btnImportTxt)
        val btnDetect = popupView.findViewById<android.widget.Button>(R.id.btnDetectBubbles)
        val btnPaste = popupView.findViewById<android.widget.Button>(R.id.btnPasteText)
        val recycler = popupView.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.recyclerTyperText)
        val tvWarning = popupView.findViewById<TextView>(R.id.tvWarning)

        // Add Floating Tools Sidebar (Compact 2-column layout to prevent overlapping with bottom typer popup)
        val toolsView = layoutInflater.inflate(R.layout.layout_typer_tools, binding.canvasContainer, false)
        val params = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            marginStart = dpToPx(12)
            topMargin = dpToPx(12)
        }
        binding.canvasContainer.addView(toolsView, params)
        // Store reference to remove later
        toolsView.tag = "TYPER_TOOLS"

        // Tools Logic
        val btnHand = toolsView.findViewById<android.widget.ImageView>(R.id.btnToolHand)
        val btnRect = toolsView.findViewById<android.widget.ImageView>(R.id.btnToolRect)
        val btnCircle = toolsView.findViewById<android.widget.ImageView>(R.id.btnToolCircle)
        val btnLasso = toolsView.findViewById<android.widget.ImageView>(R.id.btnToolLasso)
        val btnMagicWand = toolsView.findViewById<android.widget.ImageView>(R.id.btnToolMagicWand)
        val btnMerge = toolsView.findViewById<android.widget.ImageView>(R.id.btnToolMerge)
        val btnMove = toolsView.findViewById<android.widget.ImageView>(R.id.btnToolMove)
        val btnEraser = toolsView.findViewById<android.widget.ImageView>(R.id.btnToolEraser)
        val btnSmartReshape = toolsView.findViewById<android.widget.ImageView>(R.id.btnToolSmartReshape)

        fun updateSmartReshapeUI() {
            val iconTint = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appIconTint)
            btnSmartReshape?.setColorFilter(if (isTyperSmartReshapeEnabled) Color.CYAN else iconTint)
        }

        fun updateToolUI(tool: AstralCanvasView.TyperTool) {
            canvasView.currentTyperTool = tool
            val iconTint = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appIconTint)
            btnHand.setColorFilter(if (tool == AstralCanvasView.TyperTool.HAND) Color.CYAN else iconTint)
            btnRect.setColorFilter(if (tool == AstralCanvasView.TyperTool.RECT) Color.CYAN else iconTint)
            btnCircle.setColorFilter(if (tool == AstralCanvasView.TyperTool.CIRCLE) Color.CYAN else iconTint)
            btnLasso.setColorFilter(if (tool == AstralCanvasView.TyperTool.LASSO) Color.CYAN else iconTint)
            btnMagicWand?.setColorFilter(if (tool == AstralCanvasView.TyperTool.MAGIC_WAND) Color.CYAN else iconTint)
            btnMerge?.setColorFilter(if (tool == AstralCanvasView.TyperTool.MERGE) Color.CYAN else iconTint)
            btnMove?.setColorFilter(if (tool == AstralCanvasView.TyperTool.MOVE) Color.CYAN else iconTint)
            btnEraser.setColorFilter(if (tool == AstralCanvasView.TyperTool.ERASER) Color.CYAN else iconTint)
        }

        btnHand.setOnClickListener { updateToolUI(AstralCanvasView.TyperTool.HAND) }
        btnRect.setOnClickListener { updateToolUI(AstralCanvasView.TyperTool.RECT) }
        btnCircle.setOnClickListener { updateToolUI(AstralCanvasView.TyperTool.CIRCLE) }
        btnLasso.setOnClickListener { updateToolUI(AstralCanvasView.TyperTool.LASSO) }
        btnMagicWand?.setOnClickListener { updateToolUI(AstralCanvasView.TyperTool.MAGIC_WAND) }
        btnMerge?.setOnClickListener { updateToolUI(AstralCanvasView.TyperTool.MERGE) }
        btnMove?.setOnClickListener { updateToolUI(AstralCanvasView.TyperTool.MOVE) }
        btnEraser.setOnClickListener { updateToolUI(AstralCanvasView.TyperTool.ERASER) }
        btnSmartReshape?.setOnClickListener {
            isTyperSmartReshapeEnabled = !isTyperSmartReshapeEnabled
            updateSmartReshapeUI()
            val stateText = if (isTyperSmartReshapeEnabled) "ON" else "OFF"
            Toast.makeText(this@EditorActivity, "Smart Reshape: $stateText", Toast.LENGTH_SHORT).show()
        }

        updateToolUI(AstralCanvasView.TyperTool.HAND)
        updateSmartReshapeUI()

        recycler.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(this)

        // Load Styles Check
        val styles = StyleManager.getSavedStyles()
        if (styles.isEmpty()) {
            tvWarning.visibility = View.VISIBLE
        } else {
            tvWarning.visibility = View.GONE
        }

        // Init Adapter (Use stored lines)
        val styleModels = styles
        typerAdapter = TyperTextAdapter(this, typerTextLines, styleModels) { _, _ ->
            // Selection updated
        }
        recycler.adapter = typerAdapter

        btnImport.setOnClickListener {
            importTxtLauncher.launch("text/plain")
        }

        if (!bubbleProcessor.isModelAvailable()) {
            btnDetect.isEnabled = false
            btnDetect.alpha = 0.5f
            btnDetect.text = "Model Missing"
        } else {
            btnDetect.setOnClickListener {
                 detectBubbles()
            }
        }

        btnPaste.setOnClickListener {
            showPasteDialog()
        }
    }

    private fun showPasteDialog() {
        val dialog = androidx.appcompat.app.AppCompatDialog(this)
        dialog.supportRequestWindowFeature(android.view.Window.FEATURE_NO_TITLE)

        // Ensure keyboard resizes the dialog
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        val view = layoutInflater.inflate(R.layout.dialog_paste_input, null)
        dialog.setContentView(view)

        val etInput = view.findViewById<EditText>(R.id.etPasteInputDialog)
        val btnParse = view.findViewById<android.widget.Button>(R.id.btnParsePasteDialog)

        btnParse.setOnClickListener {
            val text = etInput.text.toString()
            if (text.isNotBlank()) {
                val lines = text.lines().filter { it.isNotBlank() }
                updateTyperList(lines)
                dialog.dismiss()
                Toast.makeText(this, "Parsed ${lines.size} lines", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Please enter text", Toast.LENGTH_SHORT).show()
            }
        }

        // Set Dialog width
        dialog.window?.setLayout(dpToPx(320), ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))

        dialog.show()

        // Focus and Keyboard
        etInput.requestFocus()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(etInput, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun detectTextForInpaint() {
        val bg = canvasView.getBackgroundImage()
        if (bg == null) return

        // Cloud AI engines are prompt-driven; text detection and automatic inpainting are disabled.
        if (inpaintManager.isCloudEngine()) {
            Toast.makeText(this, "Text detection and auto inpaint are disabled for cloud AI engines", Toast.LENGTH_SHORT).show()
            return
        }

        val prefs = getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)
        val detectInside = prefs.getBoolean("inpaint_detect_text_inside", true)
        val detectOutside = prefs.getBoolean("inpaint_detect_text_outside", false)
        val maskPadding = prefs.getInt("inpaint_text_padding", 2)

        val allowedLabels = mutableSetOf<Long>()
        if (detectInside) allowedLabels.add(1L)
        if (detectOutside) allowedLabels.add(2L)

        if (allowedLabels.isEmpty()) {
            Toast.makeText(this, "Please enable at least one text detection option in Settings", Toast.LENGTH_SHORT).show()
            return
        }

        loadingDialog?.show()
        lifecycleScope.launch {
            // Detect text boxes and bubble boxes concurrently/efficiently
            val textRects = bubbleProcessor.detect(bg, allowedLabels, 1.0f)
            val bubbleRects = bubbleProcessor.detect(bg, setOf(0L), 1.0f)

            if (textRects.isEmpty()) {
                withContext(Dispatchers.Main) {
                    loadingDialog?.dismiss()
                    Toast.makeText(this@EditorActivity, "No text detected", Toast.LENGTH_SHORT).show()
                }
                return@launch
            }

            // Generate tight text masks based on Otsu ink analysis, constrained to bubbles + padding
            val tightPaths = bubbleProcessor.generateTightTextMasks(bg, textRects, bubbleRects, maskPadding)

            withContext(Dispatchers.Main) {
                // Add paths to canvas inpaint mask ops
                for (path in tightPaths) {
                    canvasView.addCustomInpaintPath(path)
                }

                val detectAction = prefs.getString("inpaint_detect_button_action", "Detect + Inpaint")
                if (detectAction == "Detect Only") {
                    Toast.makeText(this@EditorActivity, "Detected ${textRects.size} text areas", Toast.LENGTH_SHORT).show()
                } else {
                    // Execute Inpaint automatically using currently selected engine
                    val regions = canvasView.getInpaintMaskRegions()

                    // Inpaint each detected region separately so no canvas-sized buffer is allocated
                    performInpaint(regions) {
                        canvasView.clearInpaintMask()
                        val activeEngine = inpaintManager.getEngine()
                        val lamaInstalled = com.astral.typer.utils.LaMaProcessor(this@EditorActivity).isModelAvailable()
                        val engineNote = when (activeEngine) {
                            InpaintManager.Engine.HYBRID -> if (lamaInstalled) "Hybrid (Solid / LaMa)" else "Smart Solid Fill"
                            InpaintManager.Engine.LAMA -> "LaMa (AI)"
                            InpaintManager.Engine.SMART_SOLID -> "Smart Solid Fill"
                            InpaintManager.Engine.OPENCV -> "OpenCV (Telea)"
                            InpaintManager.Engine.PATCHMATCH -> "Content-Aware Fill"
                            InpaintManager.Engine.WAVESPEED -> "Wavespeed AI"
                            InpaintManager.Engine.FAL -> "Fal (AI)"
                            InpaintManager.Engine.AGNES -> "Agnes (AI)"
                            InpaintManager.Engine.RUNWARE -> "Runware (AI)"
                            InpaintManager.Engine.POLLINATIONS -> "Pollinations (AI)"
                        }
                        Toast.makeText(this@EditorActivity, "Cleaned ${textRects.size} text areas via $engineNote", Toast.LENGTH_SHORT).show()
                    }
                }

                loadingDialog?.dismiss()
            }
        }
    }

    private fun detectSmartSelectedTextForInpaint(lassoPath: Path) {
        // Smart Select Text stays available for cloud AI engines: it only builds the mask, the
        // prompt-driven cloud run happens afterwards when the user applies the inpaint.
        val bg = canvasView.getBackgroundImage()
        if (bg == null) return

        if (!bubbleProcessor.isModelAvailable()) {
            Toast.makeText(this, "Text detection model not available", Toast.LENGTH_SHORT).show()
            return
        }

        val lassoBounds = RectF()
        lassoPath.computeBounds(lassoBounds, true)
        if (lassoBounds.width() < 10 || lassoBounds.height() < 10) {
            return
        }

        val prefs = getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)
        val detectInside = prefs.getBoolean("inpaint_detect_text_inside", true)
        val detectOutside = prefs.getBoolean("inpaint_detect_text_outside", false)
        val maskPadding = prefs.getInt("inpaint_text_padding", 2)

        val allowedLabels = mutableSetOf<Long>()
        if (detectInside) allowedLabels.add(1L)
        if (detectOutside) allowedLabels.add(2L)

        if (allowedLabels.isEmpty()) {
            allowedLabels.add(1L)
            allowedLabels.add(2L)
        }

        loadingDialog?.show()
        lifecycleScope.launch {
            // Expand crop around lasso path with a margin for context
            val margin = 32
            val cropLeft = (lassoBounds.left.toInt() - margin).coerceIn(0, bg.width)
            val cropTop = (lassoBounds.top.toInt() - margin).coerceIn(0, bg.height)
            val cropRight = (lassoBounds.right.toInt() + margin).coerceIn(0, bg.width)
            val cropBottom = (lassoBounds.bottom.toInt() + margin).coerceIn(0, bg.height)
            val cropW = cropRight - cropLeft
            val cropH = cropBottom - cropTop

            if (cropW <= 0 || cropH <= 0) {
                withContext(Dispatchers.Main) { loadingDialog?.dismiss() }
                return@launch
            }

            val croppedBg = Bitmap.createBitmap(bg, cropLeft, cropTop, cropW, cropH)
            val detectedLocalTextRects = bubbleProcessor.detect(croppedBg, allowedLabels, 1.0f)
            val detectedLocalBubbleRects = bubbleProcessor.detect(croppedBg, setOf(0L), 1.0f)

            // Map detected boxes back to canvas coordinates
            val candidateTextRects: List<RectF> = detectedLocalTextRects.map { r ->
                RectF(r.left + cropLeft.toFloat(), r.top + cropTop.toFloat(), r.right + cropLeft.toFloat(), r.bottom + cropTop.toFloat())
            }
            val globalBubbleRects: List<RectF> = detectedLocalBubbleRects.map { r ->
                RectF(r.left + cropLeft.toFloat(), r.top + cropTop.toFloat(), r.right + cropLeft.toFloat(), r.bottom + cropTop.toFloat())
            }

            val lassoRegion = android.graphics.Region()
            val clipRegion = android.graphics.Region(0, 0, bg.width, bg.height)
            lassoRegion.setPath(lassoPath, clipRegion)

            // Filter boxes that intersect with the drawn lasso selection
            val filteredTextRects: List<RectF> = candidateTextRects.filter { rect ->
                val rectRegion = android.graphics.Region()
                val intRect = android.graphics.Rect()
                rect.roundOut(intRect)
                rectRegion.set(intRect)
                val intersects = lassoRegion.op(rectRegion, android.graphics.Region.Op.INTERSECT)
                intersects || RectF.intersects(lassoBounds, rect)
            }

            if (filteredTextRects.isEmpty()) {
                withContext(Dispatchers.Main) {
                    loadingDialog?.dismiss()
                    Toast.makeText(this@EditorActivity, "No text detected in selection", Toast.LENGTH_SHORT).show()
                }
                return@launch
            }

            // Generate tight text masks based on Otsu ink analysis, constrained to bubbles + padding
            val tightPaths = bubbleProcessor.generateTightTextMasks(bg, filteredTextRects, globalBubbleRects, maskPadding)

            withContext(Dispatchers.Main) {
                for (path in tightPaths) {
                    canvasView.addCustomInpaintPath(path)
                }
                Toast.makeText(this@EditorActivity, "Detected ${filteredTextRects.size} text areas", Toast.LENGTH_SHORT).show()
                loadingDialog?.dismiss()
            }
        }
    }

    private fun exitTyperMode() {
        // Must set flag FALSE first so OnDismissListener doesn't respawn it
        isTyperModeActive = false

        if (typerPopup != null) {
            typerPopup?.dismiss()
            typerPopup = null
        }

        // Remove tools sidebar
        val toolsView = binding.canvasContainer.findViewWithTag<View>("TYPER_TOOLS")
        if (toolsView != null) {
            binding.canvasContainer.removeView(toolsView)
        }

        canvasView.setTyperMode(false)
        canvasView.setDetectedBubbles(emptyList())

        // Reset UI
        binding.bottomMenuContainer.visibility = View.VISIBLE
        binding.btnTopTyper.setColorFilter(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appIconTint))

        if (currentMenuType == "TYPER") {
            currentMenuType = null
        }
    }

    private fun updateTyperList(lines: List<String>) {
        typerTextLines = lines
        val styles = StyleManager.getSavedStyles()
        typerAdapter = TyperTextAdapter(this, typerTextLines, styles) { _, _ -> }

        if (typerPopup != null && typerPopup!!.isShowing) {
             val recycler = typerPopup!!.contentView.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.recyclerTyperText)
             recycler.adapter = typerAdapter
        }
    }

    private fun detectBubbles() {
        val bg = canvasView.getBackgroundImage()
        if (bg == null) {
            Toast.makeText(this, "No image to detect", Toast.LENGTH_SHORT).show()
            return
        }

        // User Request: Center loading animation and ensure it's not covered by Popup.
        // Use a Dialog to ensure z-order above PopupWindow.
        loadingDialog?.show()

        lifecycleScope.launch {
            // Class 0 (bubble). Increase boxScale to 0.90 as requested
            val rects = bubbleProcessor.detect(bg, setOf(0L), 0.90f)
            withContext(Dispatchers.Main) {
                loadingDialog?.dismiss()

                if (rects.isNotEmpty()) {
                    val bubbles = rects.map { com.astral.typer.views.AstralCanvasView.TyperBubble(it, true) }
                    canvasView.setDetectedBubbles(bubbles)
                    Toast.makeText(this@EditorActivity, "Detected ${rects.size} bubbles", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this@EditorActivity, "No bubbles detected", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // Non-rendering marker span used inside the menu EditText so canvas-scale AbsoluteSizeSpan
    // values (e.g. 100px) do not drastically enlarge text inside the 14sp editor input field.
    private class EditorAbsoluteSizeMarkerSpan(val size: Int)

    private fun buildDisplaySpannableForEditor(source: CharSequence): SpannableStringBuilder {
        val sb = SpannableStringBuilder(source)
        val sizeSpans = sb.getSpans(0, sb.length, android.text.style.AbsoluteSizeSpan::class.java)
        for (span in sizeSpans) {
            val sStart = sb.getSpanStart(span)
            val sEnd = sb.getSpanEnd(span)
            val flags = sb.getSpanFlags(span)
            sb.removeSpan(span)
            if (sStart >= 0 && sEnd >= sStart) {
                sb.setSpan(EditorAbsoluteSizeMarkerSpan(span.size), sStart, sEnd, flags)
            }
        }
        return sb
    }

    private fun buildLayerTextFromEditable(editable: CharSequence): SpannableStringBuilder {
        val sb = SpannableStringBuilder(editable)
        val markerSpans = sb.getSpans(0, sb.length, EditorAbsoluteSizeMarkerSpan::class.java)
        for (marker in markerSpans) {
            val sStart = sb.getSpanStart(marker)
            val sEnd = sb.getSpanEnd(marker)
            val flags = sb.getSpanFlags(marker)
            sb.removeSpan(marker)
            if (sStart >= 0 && sEnd >= sStart) {
                sb.setSpan(android.text.style.AbsoluteSizeSpan(marker.size), sStart, sEnd, flags)
            }
        }
        return sb
    }

    private fun getSelectedSpanSize(et: EditText, layer: TextLayer): Int {
        val selStart = minOf(et.selectionStart, et.selectionEnd).coerceAtLeast(0)
        val selEnd = maxOf(et.selectionStart, et.selectionEnd).coerceAtLeast(selStart)
        val markerSize = et.editableText.getSpans(selStart, selEnd, EditorAbsoluteSizeMarkerSpan::class.java).firstOrNull()?.size
        if (markerSize != null) return markerSize
        val absSize = et.editableText.getSpans(selStart, selEnd, android.text.style.AbsoluteSizeSpan::class.java).firstOrNull()?.size
        return absSize ?: layer.fontSize.toInt()
    }

    // --- Shared Input Field ---
    private fun createInputView(layer: TextLayer, isEditable: Boolean): View {
        val inputContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 8, 16, 8)
            background = GradientDrawable().apply {
                setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appInputBgColor))
                setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appInputBorderColor))
                cornerRadius = dpToPx(8).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(16, 8, 16, 8)
            }
        }

        val editText = EditText(this).apply {
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            setText(buildDisplaySpannableForEditor(layer.text)) // Copies spans without enlarging menu text
            textSize = 14f
            setHint("Type here...")
            setHintTextColor(Color.GRAY)
            background = null // Remove default underline
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )

            if (!isEditable) {
                inputType = 0
                setTextIsSelectable(true)
                keyListener = null
            }

            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (s != null) {
                        layer.text = buildLayerTextFromEditable(s)
                        canvasView.invalidate()
                    }
                }
            })
        }
        activeEditText = editText
        inputContainer.addView(editText)
        return inputContainer
    }

    private fun applySpanToSelection(span: Any) {
        val et = activeEditText ?: return
        val start = et.selectionStart
        val end = et.selectionEnd

        val actualStart = if (start != -1 && end != -1 && start != end) minOf(start, end) else 0
        val actualEnd = if (start != -1 && end != -1 && start != end) maxOf(start, end) else et.length()

        // Toggle Logic for StyleSpan, UnderlineSpan, StrikethroughSpan
        if (span is StyleSpan) {
            val targetStyle = span.style
            val existingSpans = et.editableText.getSpans(actualStart, actualEnd, StyleSpan::class.java)
            // Check if ALL characters in the selection currently have the target style active
            var allHaveTargetStyle = (actualStart < actualEnd)
            for (i in actualStart until actualEnd) {
                val charSpans = et.editableText.getSpans(i, i + 1, StyleSpan::class.java)
                val hasStyle = charSpans.any {
                    if (targetStyle == Typeface.BOLD) (it.style == Typeface.BOLD || it.style == Typeface.BOLD_ITALIC)
                    else if (targetStyle == Typeface.ITALIC) (it.style == Typeface.ITALIC || it.style == Typeface.BOLD_ITALIC)
                    else it.style == targetStyle
                }
                if (!hasStyle) {
                    allHaveTargetStyle = false
                    break
                }
            }

            // Remove/adjust existing style spans overlapping with actualStart..actualEnd
            for (s in existingSpans) {
                val sStart = et.editableText.getSpanStart(s)
                val sEnd = et.editableText.getSpanEnd(s)
                val sStyle = s.style

                val affectsTarget = if (targetStyle == Typeface.BOLD) (sStyle == Typeface.BOLD || sStyle == Typeface.BOLD_ITALIC)
                else if (targetStyle == Typeface.ITALIC) (sStyle == Typeface.ITALIC || sStyle == Typeface.BOLD_ITALIC)
                else sStyle == targetStyle

                if (affectsTarget) {
                    et.editableText.removeSpan(s)
                    val otherStyle = if (sStyle == Typeface.BOLD_ITALIC) {
                        if (targetStyle == Typeface.BOLD) Typeface.ITALIC else Typeface.BOLD
                    } else null

                    // Restore preceding part of span if outside selection
                    if (sStart < actualStart) {
                        et.editableText.setSpan(StyleSpan(sStyle), sStart, actualStart, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    // Restore succeeding part of span if outside selection
                    if (sEnd > actualEnd) {
                        et.editableText.setSpan(StyleSpan(sStyle), actualEnd, sEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    // If removing target style from BOLD_ITALIC inside selection, preserve the remaining style
                    if (otherStyle != null) {
                        val intersectStart = maxOf(sStart, actualStart)
                        val intersectEnd = minOf(sEnd, actualEnd)
                        if (intersectStart < intersectEnd) {
                            et.editableText.setSpan(StyleSpan(otherStyle), intersectStart, intersectEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                    }
                }
            }

            if (!allHaveTargetStyle) {
                // If turning on targetStyle, merge with existing complementary style if present
                var i = actualStart
                while (i < actualEnd) {
                    val charSpans = et.editableText.getSpans(i, i + 1, StyleSpan::class.java)
                    val compStyle = if (targetStyle == Typeface.BOLD) Typeface.ITALIC else Typeface.BOLD
                    val hasComp = charSpans.any { it.style == compStyle || it.style == Typeface.BOLD_ITALIC }

                    var subEnd = i + 1
                    while (subEnd < actualEnd) {
                        val nextSpans = et.editableText.getSpans(subEnd, subEnd + 1, StyleSpan::class.java)
                        val nextHasComp = nextSpans.any { it.style == compStyle || it.style == Typeface.BOLD_ITALIC }
                        if (nextHasComp != hasComp) break
                        subEnd++
                    }

                    val styleToApply = if (hasComp) Typeface.BOLD_ITALIC else targetStyle
                    et.editableText.setSpan(StyleSpan(styleToApply), i, subEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    i = subEnd
                }
            }
        } else if (span is UnderlineSpan) {
            val existing = et.editableText.getSpans(actualStart, actualEnd, UnderlineSpan::class.java)
            if (existing.isNotEmpty()) {
                for (s in existing) et.editableText.removeSpan(s)
            } else {
                et.editableText.setSpan(span, actualStart, actualEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        } else if (span is StrikethroughSpan) {
            val existing = et.editableText.getSpans(actualStart, actualEnd, StrikethroughSpan::class.java)
            if (existing.isNotEmpty()) {
                for (s in existing) et.editableText.removeSpan(s)
            } else {
                et.editableText.setSpan(span, actualStart, actualEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        } else if (span is ForegroundColorSpan) {
            val existing = et.editableText.getSpans(actualStart, actualEnd, ForegroundColorSpan::class.java)
            for (s in existing) et.editableText.removeSpan(s)
            et.editableText.setSpan(span, actualStart, actualEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        } else if (span is android.text.style.BackgroundColorSpan) {
            val existing = et.editableText.getSpans(actualStart, actualEnd, android.text.style.BackgroundColorSpan::class.java)
            for (s in existing) et.editableText.removeSpan(s)
            if (span.backgroundColor != Color.TRANSPARENT) {
                et.editableText.setSpan(span, actualStart, actualEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        } else if (span is CustomTypefaceSpan) {
            val existing = et.editableText.getSpans(actualStart, actualEnd, CustomTypefaceSpan::class.java)
            for (s in existing) et.editableText.removeSpan(s)
            et.editableText.setSpan(span, actualStart, actualEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        } else if (span is android.text.style.AbsoluteSizeSpan) {
            val existingAbs = et.editableText.getSpans(actualStart, actualEnd, android.text.style.AbsoluteSizeSpan::class.java)
            for (s in existingAbs) {
                val sStart = et.editableText.getSpanStart(s)
                val sEnd = et.editableText.getSpanEnd(s)
                val sSize = s.size
                et.editableText.removeSpan(s)
                if (sStart < actualStart) {
                    et.editableText.setSpan(EditorAbsoluteSizeMarkerSpan(sSize), sStart, actualStart, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                if (sEnd > actualEnd) {
                    et.editableText.setSpan(EditorAbsoluteSizeMarkerSpan(sSize), actualEnd, sEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            val existingMarkers = et.editableText.getSpans(actualStart, actualEnd, EditorAbsoluteSizeMarkerSpan::class.java)
            for (s in existingMarkers) {
                val sStart = et.editableText.getSpanStart(s)
                val sEnd = et.editableText.getSpanEnd(s)
                val sSize = s.size
                et.editableText.removeSpan(s)
                if (sStart < actualStart) {
                    et.editableText.setSpan(EditorAbsoluteSizeMarkerSpan(sSize), sStart, actualStart, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                if (sEnd > actualEnd) {
                    et.editableText.setSpan(EditorAbsoluteSizeMarkerSpan(sSize), actualEnd, sEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            et.editableText.setSpan(EditorAbsoluteSizeMarkerSpan(span.size), actualStart, actualEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        } else if (span is com.astral.typer.utils.LetterSpacingSpan) {
            val existing = et.editableText.getSpans(actualStart, actualEnd, com.astral.typer.utils.LetterSpacingSpan::class.java)
            for (s in existing) et.editableText.removeSpan(s)
            et.editableText.setSpan(span, actualStart, actualEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        } else if (span is com.astral.typer.utils.StrokeSpan) {
            val existing = et.editableText.getSpans(actualStart, actualEnd, com.astral.typer.utils.StrokeSpan::class.java)
            for (s in existing) et.editableText.removeSpan(s)
            et.editableText.setSpan(span, actualStart, actualEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        } else {
            // For other spans just apply (replace)
            et.editableText.setSpan(span, actualStart, actualEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

        val layer = canvasView.getSelectedLayer() as? TextLayer
        if (layer != null) {
            val len = et.editableText.length
            if (len > 0) {
                val spans = et.editableText.getSpans(0, len, StyleSpan::class.java)
                layer.isBold = spans.any { (it.style == Typeface.BOLD || it.style == Typeface.BOLD_ITALIC) && et.editableText.getSpanStart(it) == 0 && et.editableText.getSpanEnd(it) == len } || layer.typeface.isBold
                layer.isItalic = spans.any { (it.style == Typeface.ITALIC || it.style == Typeface.BOLD_ITALIC) && et.editableText.getSpanStart(it) == 0 && et.editableText.getSpanEnd(it) == len } || layer.typeface.isItalic
                layer.isUnderline = et.editableText.getSpans(0, len, UnderlineSpan::class.java).any { et.editableText.getSpanStart(it) == 0 && et.editableText.getSpanEnd(it) == len }
                layer.isStrikethrough = et.editableText.getSpans(0, len, StrikethroughSpan::class.java).any { et.editableText.getSpanStart(it) == 0 && et.editableText.getSpanEnd(it) == len }
            } else {
                layer.isBold = false
                layer.isItalic = false
                layer.isUnderline = false
                layer.isStrikethrough = false
            }
            layer.text = buildLayerTextFromEditable(et.editableText)
            canvasView.invalidate()
        }
    }

    // --- QUICK EDIT MENU ---
    private fun showQuickEditMenu() {
        val container = prepareContainer()

        // Custom setup for Quick Edit: Hide standard bottom menu and adjust container
        binding.bottomMenuContainer.visibility = View.GONE
        binding.propertyDetailContainer.layoutParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
        binding.propertyDetailContainer.requestLayout()

        val layer = canvasView.getSelectedLayer() as? TextLayer ?: return
        val originalText = SpannableStringBuilder(layer.text)

        container.addView(createInputView(layer, true))

        // Move cursor to end
        activeEditText?.let { et ->
            et.setSelection(et.text.length)
        }

        val toolbarScroll = HorizontalScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
        }

        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = 7f // 7 items
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setPadding(0, 8, 0, 0)
        }

        // Helper for icons
        fun addIcon(iconRes: Int, onClick: (View) -> Unit) {
            val btn = android.widget.ImageView(this).apply {
                setImageResource(iconRes)
                setColorFilter(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appIconTint))
                setPadding(0, 16, 0, 16)
                scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
                // Use weight to distribute evenly
                layoutParams = LinearLayout.LayoutParams(0, dpToPx(50), 1f)
                setOnClickListener(onClick)
            }
            toolbar.addView(btn)
        }

        // 1. Cancel (X)
        addIcon(R.drawable.ic_close) {
            // Restore text
            layer.text = originalText
            canvasView.invalidate()
            hidePropertyDetail()
            showPropertiesMenu()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(window.decorView.windowToken, 0)
        }

        // 2. Align Cycle
        val startAlignIcon = when (layer.textAlign) {
            Layout.Alignment.ALIGN_NORMAL -> R.drawable.ic_format_align_left
            Layout.Alignment.ALIGN_CENTER -> R.drawable.ic_format_align_center
            else -> R.drawable.ic_format_align_right
        }
        addIcon(startAlignIcon) { view ->
            val nextAlign = when (layer.textAlign) {
                Layout.Alignment.ALIGN_NORMAL -> Layout.Alignment.ALIGN_CENTER
                Layout.Alignment.ALIGN_CENTER -> Layout.Alignment.ALIGN_OPPOSITE
                else -> Layout.Alignment.ALIGN_NORMAL
            }
            layer.textAlign = nextAlign
            layer.isJustified = false
            val nextIcon = when (nextAlign) {
                Layout.Alignment.ALIGN_NORMAL -> R.drawable.ic_format_align_left
                Layout.Alignment.ALIGN_CENTER -> R.drawable.ic_format_align_center
                else -> R.drawable.ic_format_align_right
            }
            (view as android.widget.ImageView).setImageResource(nextIcon)
            canvasView.invalidate()
        }

        // 3. Bold Toggle
        addIcon(R.drawable.ic_format_bold) {
            applySpanToSelection(StyleSpan(Typeface.BOLD))
            canvasView.invalidate()
        }

        // 4. Italic Toggle
        addIcon(R.drawable.ic_format_italic) {
            applySpanToSelection(StyleSpan(Typeface.ITALIC))
            canvasView.invalidate()
        }

        // 5. Overflow (Dots)
        addIcon(R.drawable.ic_more_vert) { view ->
            val popup = androidx.appcompat.widget.PopupMenu(this, view)
            popup.menu.add("UPPERCASE")
            popup.menu.add("lowercase")
            popup.menu.add("Capitalize Each Word")
            popup.setOnMenuItemClickListener { item ->
                val currentText = activeEditText?.text?.toString() ?: ""
                val type = when (item.title) {
                    "UPPERCASE" -> "UPPERCASE"
                    "lowercase" -> "LOWERCASE"
                    "Capitalize Each Word" -> "CAPITALIZE"
                    else -> "NORMAL"
                }
                layer.caseType = type
                val newText = when (type) {
                    "UPPERCASE" -> currentText.uppercase()
                    "LOWERCASE" -> currentText.lowercase()
                    "CAPITALIZE" -> {
                         currentText.split(" ").joinToString(" ") {
                             it.replaceFirstChar { char -> char.uppercase() }
                         }
                    }
                    else -> currentText
                }
                activeEditText?.setText(newText)
                canvasView.invalidate()
                true
            }
            popup.show()
        }

        // 6. Shape Toggle (Oval/Rect)
        addIcon(if (layer.isOval) R.drawable.ic_shape_oval else R.drawable.ic_crop_square) { view ->
            layer.isOval = !layer.isOval
            (view as android.widget.ImageView).setImageResource(if (layer.isOval) R.drawable.ic_shape_oval else R.drawable.ic_crop_square)
            canvasView.invalidate()
        }

        // 7. Done (Check)
        addIcon(R.drawable.ic_check) {
            hidePropertyDetail()
            showPropertiesMenu()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(window.decorView.windowToken, 0)
        }

        toolbarScroll.addView(toolbar)
        container.addView(toolbarScroll)
    }

    // --- FONT MENU ---
    private fun showFontPicker(initialTab: String? = null, initialSearchQuery: String = "") {
        isFontPickerVisible = true
        val container = prepareContainer()
        val layer = canvasView.getSelectedLayer() as? TextLayer ?: return
        var currentSearchQuery = initialSearchQuery

        container.addView(createInputView(layer, false))

        val tabsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val tabsLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 8, 0, 8) }
        }
        tabsScroll.addView(tabsLayout)

        val contentContainer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val tabButtons = mutableListOf<TextView>()

        fun updateTabStyles(activeName: String) {
            for (btn in tabButtons) {
                if (btn.text == activeName) {
                    btn.setTextColor(Color.CYAN)
                    btn.alpha = 1.0f
                    btn.post { tabsScroll.smoothScrollTo(btn.left, 0) }
                } else {
                    btn.setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary))
                    btn.alpha = 0.6f
                }
            }
        }

        fun getSortedFontsForEditor(fontsList: List<com.astral.typer.utils.FontManager.FontItem>): List<com.astral.typer.utils.FontManager.FontItem> {
            val fontPrefs = getSharedPreferences("font_prefs", MODE_PRIVATE)
            val orderBy = fontPrefs.getString("font_order_by", "Name") ?: "Name"

            val sortedList = when (orderBy) {
                "Latest Installed" -> {
                    fontsList.sortedWith(compareByDescending<com.astral.typer.utils.FontManager.FontItem> { item ->
                        if (item.path != null) {
                            val file = if (item.path.startsWith("std_cache:")) {
                                File(filesDir, "std_fonts_cache/${item.path.substringAfter("std_cache:")}")
                            } else {
                                File(item.path)
                            }
                            if (file.exists()) file.lastModified() else 0L
                        } else {
                            0L
                        }
                    }.thenBy { it.name.lowercase() })
                }
                "Most Used" -> {
                    val usagePrefs = getSharedPreferences("font_usage_prefs", MODE_PRIVATE)
                    fontsList.sortedWith(compareByDescending<com.astral.typer.utils.FontManager.FontItem> { item ->
                        val key = item.path ?: item.name
                        usagePrefs.getInt(key, 0)
                    }.thenBy { it.name.lowercase() })
                }
                else -> { // "Name"
                    fontsList.sortedBy { it.name.lowercase() }
                }
            }

            val defaultFont = sortedList.find { it.name.equals("Default", ignoreCase = true) }
            return if (defaultFont != null) {
                listOf(defaultFont) + sortedList.filter { !it.name.equals("Default", ignoreCase = true) }
            } else {
                sortedList
            }
        }

        // Tab Logic
        fun loadTab(type: String) {
            updateTabStyles(type)
            contentContainer.removeAllViews()

            val outerLayout = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = FrameLayout.LayoutParams(
                     ViewGroup.LayoutParams.MATCH_PARENT,
                     ViewGroup.LayoutParams.MATCH_PARENT
                )
            }

            // Search Header Container
            val searchHeaderLayout = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                     ViewGroup.LayoutParams.MATCH_PARENT,
                     ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(16, 0, 16, 8) }
            }

            // Search Bar
            val searchInput = EditText(this).apply {
                hint = "Search fonts..."
                setHintTextColor(Color.GRAY)
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                textSize = 14f
                setPadding(16, 8, 16, 8)
                background = GradientDrawable().apply {
                     setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor)); setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                     cornerRadius = dpToPx(8).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                     0,
                     dpToPx(36),
                     1f
                )
                maxLines = 1
                inputType = android.text.InputType.TYPE_CLASS_TEXT
                if (currentSearchQuery.isNotEmpty()) {
                    setText(currentSearchQuery)
                    setSelection(currentSearchQuery.length)
                }
            }
            searchHeaderLayout.addView(searchInput)
            outerLayout.addView(searchHeaderLayout)

            // Vertical List Container
            val scroll = ScrollView(this).apply {
                isVerticalScrollBarEnabled = false
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }

            val list = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(16, 0, 16, 0)
            }
            scroll.addView(list)
            outerLayout.addView(scroll)
            contentContainer.addView(outerLayout)

            if (type == "My Font") {
                val btnImport = TextView(this).apply {
                    text = "+ Import"
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                    setPadding(24, 16, 24, 16)
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { setMargins(0, 0, 0, 16) }
                    background = GradientDrawable().apply {
                        setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                    setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                    cornerRadius = dpToPx(8).toFloat()
                    }
                    setOnClickListener { importFontLauncher.launch("*/*") }
                }
                list.addView(btnImport)
            }

            val progressBar = android.widget.ProgressBar(this).apply {
                isIndeterminate = true
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { gravity = Gravity.CENTER }
            }
            list.addView(progressBar)

            if (type == "Store") {
                lifecycleScope.launch(Dispatchers.IO) {
                    val storeItems = com.astral.typer.utils.GoogleFontStoreManager.getGoogleFonts(this@EditorActivity)
                    withContext(Dispatchers.Main) {
                        if (list.childCount > 0 && list.getChildAt(list.childCount - 1) == progressBar) {
                            list.removeView(progressBar)
                        }

                        if (storeItems.isEmpty()) {
                            val tvEmpty = TextView(this@EditorActivity).apply {
                                text = "No online fonts found or internet connection required."
                                setTextColor(Color.GRAY)
                                setPadding(16, 16, 16, 16)
                            }
                            list.addView(tvEmpty)
                            return@withContext
                        }

                        var storePageSize = 50
                        var storeCurrentPage = 1
                        var selectedStoreCategory = "All"

                        val categories = arrayOf("All", "Serif", "Sans-Serif", "Monospace", "Display", "Handwriting")
                        val categorySpinner = android.widget.Spinner(this@EditorActivity).apply {
                            background = GradientDrawable().apply {
                                setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                                setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                                cornerRadius = dpToPx(8).toFloat()
                            }
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                dpToPx(36)
                            ).apply { setMargins(dpToPx(8), 0, 0, 0) }
                        }
                        val catAdapter = android.widget.ArrayAdapter(this@EditorActivity, com.astral.typer.R.layout.item_spinner, categories)
                        catAdapter.setDropDownViewResource(com.astral.typer.R.layout.item_spinner_dropdown)
                        categorySpinner.adapter = catAdapter
                        try {
                            categorySpinner.setPopupBackgroundDrawable(android.graphics.drawable.ColorDrawable(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appSurfaceColor)))
                        } catch (_: Exception) {}

                        searchHeaderLayout.addView(categorySpinner)

                        fun renderStoreFonts(query: String, resetPage: Boolean) {
                            if (resetPage) {
                                storeCurrentPage = 1
                            }
                            list.removeAllViews()

                            val filtered = storeItems.filter { item ->
                                val matchesCategory = if (selectedStoreCategory.equals("All", ignoreCase = true)) {
                                    true
                                } else {
                                    val catNorm = item.category?.replace("-", "")?.replace(" ", "")?.lowercase() ?: ""
                                    val targetNorm = selectedStoreCategory.replace("-", "").replace(" ", "").lowercase()
                                    catNorm == targetNorm
                                }
                                val matchesQuery = query.isEmpty() || item.family.contains(query, ignoreCase = true)
                                matchesCategory && matchesQuery
                            }.sortedBy { it.family.lowercase() }

                            val displayCount = storeCurrentPage * storePageSize
                            val limited = filtered.take(displayCount)

                            for (item in limited) {

                                val isAlreadyInstalled = item.isDownloaded
                                val isActive = !layer.fontPath.isNullOrEmpty() && item.localPath != null && layer.fontPath == item.localPath

                                val itemLayout = LinearLayout(this@EditorActivity).apply {
                                    orientation = LinearLayout.HORIZONTAL
                                    setPadding(16, 16, 16, 16)
                                    gravity = Gravity.CENTER_VERTICAL
                                    layoutParams = LinearLayout.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.WRAP_CONTENT
                                    ).apply { setMargins(0, 4, 0, 4) }

                                    val strokeColor = if (isActive) Color.CYAN else com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor)
                                    val strokeWidth = if (isActive) dpToPx(2) else dpToPx(1)

                                    background = GradientDrawable().apply {
                                        setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                                        setStroke(strokeWidth, strokeColor)
                                        cornerRadius = dpToPx(8).toFloat()
                                    }
                                }

                                val tvName = TextView(this@EditorActivity).apply {
                                    text = item.family
                                    textSize = 16f
                                    setTextColor(if (isActive) Color.CYAN else com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                                    alpha = if (isAlreadyInstalled) 1.0f else 0.4f
                                    gravity = Gravity.CENTER_VERTICAL or Gravity.START
                                    maxLines = 1
                                    ellipsize = android.text.TextUtils.TruncateAt.END
                                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                                }

                                tvName.tag = item.family
                                if (item.typeface != null) {
                                    try { tvName.typeface = item.typeface } catch (_: Throwable) {}
                                } else {
                                    val expectedFamily = item.family
                                    lifecycleScope.launch(Dispatchers.IO) {
                                        val tf = com.astral.typer.utils.GoogleFontStoreManager.loadPreviewTypeface(this@EditorActivity, item)
                                        if (tf != null) {
                                            withContext(Dispatchers.Main) {
                                                if (!isDestroyed && !isFinishing && isFontPickerVisible && tvName.tag == expectedFamily) {
                                                    try { tvName.typeface = tf } catch (_: Throwable) {}
                                                }
                                            }
                                        }
                                    }
                                }

                                val btnAction = TextView(this@EditorActivity).apply {
                                    text = if (isAlreadyInstalled) "Installed" else "Download"
                                    textSize = 12f
                                    setTextColor(if (isAlreadyInstalled) Color.GREEN else Color.CYAN)
                                    setPadding(16, 8, 16, 8)
                                    background = GradientDrawable().apply {
                                        setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                                        setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                                        cornerRadius = dpToPx(4).toFloat()
                                    }
                                }

                                itemLayout.setOnClickListener {
                                    if (item.isDownloaded && item.localPath != null && item.typeface != null) {
                                        val fontId = item.localPath
                                        if (fontId != null) {
                                            val usagePrefs = getSharedPreferences("font_usage_prefs", Context.MODE_PRIVATE)
                                            val currentUsage = usagePrefs.getInt(fontId, 0)
                                            usagePrefs.edit().putInt(fontId, currentUsage + 1).apply()
                                        }
                                        val et = activeEditText
                                        if (et != null && et.selectionStart != et.selectionEnd) {
                                            applySpanToSelection(CustomTypefaceSpan(item.typeface!!, item.localPath))
                                        } else {
                                            layer.typeface = item.typeface!!
                                            layer.fontPath = item.localPath
                                            canvasView.invalidate()
                                        }
                                        showFontPicker(type, currentSearchQuery)
                                    } else {
                                        btnAction.text = "Downloading..."
                                        btnAction.isEnabled = false
                                        lifecycleScope.launch {
                                            val success = com.astral.typer.utils.GoogleFontStoreManager.downloadFont(this@EditorActivity, item)
                                            if (success && item.typeface != null && item.localPath != null) {
                                                Toast.makeText(this@EditorActivity, "Downloaded ${item.family}", Toast.LENGTH_SHORT).show()
                                                tvName.alpha = 1.0f
                                                btnAction.text = "Installed"
                                                btnAction.setTextColor(Color.GREEN)

                                                val et = activeEditText
                                                if (et != null && et.selectionStart != et.selectionEnd) {
                                                    applySpanToSelection(CustomTypefaceSpan(item.typeface!!, item.localPath))
                                                } else {
                                                    layer.typeface = item.typeface!!
                                                    layer.fontPath = item.localPath
                                                    canvasView.invalidate()
                                                }
                                                showFontPicker(type, currentSearchQuery)
                                            } else {
                                                Toast.makeText(this@EditorActivity, "Failed to download font", Toast.LENGTH_SHORT).show()
                                                btnAction.text = "Download"
                                                btnAction.isEnabled = true
                                            }
                                        }
                                    }
                                }

                                itemLayout.addView(tvName)
                                itemLayout.addView(btnAction)
                                list.addView(itemLayout)
                            }

                            if (filtered.size > displayCount) {
                                val btnLoadMore = TextView(this@EditorActivity).apply {
                                    text = "Load More"
                                    textSize = 14f
                                    gravity = Gravity.CENTER
                                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                                    setPadding(16, 20, 16, 20)
                                    background = GradientDrawable().apply {
                                        setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                                        setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                                        cornerRadius = dpToPx(8).toFloat()
                                    }
                                    layoutParams = LinearLayout.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.WRAP_CONTENT
                                    ).apply { setMargins(0, 12, 0, 12) }

                                    setOnClickListener {
                                        storeCurrentPage++
                                        renderStoreFonts(query, false)
                                    }
                                }
                                list.addView(btnLoadMore)
                            }
                        }

                        categorySpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                                selectedStoreCategory = categories[position]
                                renderStoreFonts(searchInput.text.toString().trim(), true)
                            }
                            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
                        }

                        renderStoreFonts(currentSearchQuery.trim(), true)

                        searchInput.addTextChangedListener(object: TextWatcher {
                            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                                currentSearchQuery = s?.toString() ?: ""
                                renderStoreFonts(currentSearchQuery.trim(), true)
                            }
                            override fun afterTextChanged(s: Editable?) {}
                        })
                    }
                }
                return
            }

            // Async Load
            kotlin.concurrent.thread {
                val allFonts = FontManager.getStandardFonts(this) + FontManager.getCustomFonts(this)
                val fontsRaw = when(type) {
                    "Standard" -> FontManager.getStandardFonts(this)
                    "My Font" -> FontManager.getCustomFonts(this)
                    "Favorite" -> FontManager.getFavoriteFonts(this)
                    else -> {
                        val fontPrefs = getSharedPreferences("font_prefs", Context.MODE_PRIVATE)
                        allFonts.filter { font ->
                            val fontId = font.path ?: font.name
                            val assigned = fontPrefs.getStringSet("font_categories_$fontId", emptySet()) ?: emptySet()
                            assigned.contains(type)
                        }
                    }
                }
                val fonts = getSortedFontsForEditor(fontsRaw)

                runOnUiThread {
                    if (isDestroyed || isFinishing || !isFontPickerVisible) return@runOnUiThread
                    if (list.childCount > 0 && list.getChildAt(list.childCount - 1) == progressBar) {
                        list.removeView(progressBar)
                    }

                    val renderFonts = { query: String ->
                        // Clear existing font items (Keep Import button if My Font)
                        val startIndex = if (type == "My Font") 1 else 0
                        while (list.childCount > startIndex) {
                            list.removeViewAt(startIndex)
                        }

                        val filtered = if (query.isEmpty()) fonts else fonts.filter { it.name.contains(query, ignoreCase = true) }

                        val activeFontIndex = filtered.indexOfFirst { f ->
                            if (!layer.fontPath.isNullOrEmpty()) {
                                FontManager.isMatchingFont(f, layer.fontPath, fonts)
                            } else {
                                f.typeface == layer.typeface
                            }
                        }

                        val baseLimit = 50
                        val limit = if (activeFontIndex >= baseLimit) activeFontIndex + 10 else baseLimit
                        var count = 0
                        var activeFontView: View? = null

                        for (font in filtered) {
                            if (count >= limit && query.isEmpty()) break
                            count++

                            val isActive = if (!layer.fontPath.isNullOrEmpty()) {
                                FontManager.isMatchingFont(font, layer.fontPath, fonts)
                            } else {
                                font.typeface == layer.typeface
                            }

                            val itemLayout = LinearLayout(this).apply {
                                orientation = LinearLayout.HORIZONTAL
                                setPadding(16, 16, 16, 16)
                                gravity = Gravity.CENTER_VERTICAL
                                layoutParams = LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT
                                ).apply { setMargins(0, 4, 0, 4) }

                                val strokeColor = if (isActive) Color.CYAN else com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor)
                                val strokeWidth = if (isActive) dpToPx(2) else dpToPx(1)

                                background = GradientDrawable().apply {
                                    setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                                    setStroke(strokeWidth, strokeColor)
                                    cornerRadius = dpToPx(8).toFloat()
                                }

                                setOnClickListener {
                                    val fontId = if (font.isCustom) font.path else font.name
                                    if (fontId != null) {
                                        val usagePrefs = getSharedPreferences("font_usage_prefs", Context.MODE_PRIVATE)
                                        val currentUsage = usagePrefs.getInt(fontId, 0)
                                        usagePrefs.edit().putInt(fontId, currentUsage + 1).apply()
                                    }

                                    val et = activeEditText
                                    if (et != null && et.selectionStart != et.selectionEnd) {
                                         val fontPath = if (font.isCustom) font.path else font.name
                                         applySpanToSelection(CustomTypefaceSpan(font.typeface ?: Typeface.DEFAULT, fontPath))
                                    } else {
                                        layer.typeface = font.typeface ?: Typeface.DEFAULT
                                        layer.fontPath = if (font.isCustom) font.path else font.name // Save Identifier
                                        canvasView.invalidate()
                                    }
                                    showFontPicker(type, currentSearchQuery)
                                }
                            }

                            if (isActive) {
                                activeFontView = itemLayout
                            }

                            val tvName = TextView(this).apply {
                                text = font.name
                                typeface = font.typeface
                                textSize = 16f
                                setTextColor(if (isActive) Color.CYAN else com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                                maxLines = 1
                                ellipsize = android.text.TextUtils.TruncateAt.END
                                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                            }

                            val btnStar = TextView(this).apply {
                                text = if (font.isFavorite) "★" else "☆"
                                setTextColor(Color.YELLOW)
                                textSize = 24f
                                setPadding(16, 0, 0, 0)
                                setOnClickListener {
                                    FontManager.toggleFavorite(this@EditorActivity, font)
                                    text = if (font.isFavorite) "★" else "☆"
                                    if (type == "Favorite" && !font.isFavorite) loadTab("Favorite")
                                }
                            }

                            itemLayout.addView(tvName)
                            itemLayout.addView(btnStar)
                            list.addView(itemLayout)
                        }

                        if (activeFontView != null) {
                            activeFontView.post {
                                scroll.smoothScrollTo(0, activeFontView.top)
                            }
                        }

                        if (filtered.size > limit && query.isEmpty()) {
                             val moreBtn = TextView(this).apply {
                                 text = "Load more..."
                                 setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary))
                                 setPadding(16,16,16,16)
                                 gravity = Gravity.CENTER
                                 setOnClickListener {
                                     for (i in limit until filtered.size) {
                                         val font = filtered[i]
                                         val itemLayout = LinearLayout(this@EditorActivity).apply {
                                             orientation = LinearLayout.HORIZONTAL
                                             setPadding(16, 16, 16, 16)
                                             gravity = Gravity.CENTER_VERTICAL
                                             layoutParams = LinearLayout.LayoutParams(
                                                 ViewGroup.LayoutParams.MATCH_PARENT,
                                                 ViewGroup.LayoutParams.WRAP_CONTENT
                                             ).apply { setMargins(0, 4, 0, 4) }

                                             background = GradientDrawable().apply {
                                                 setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                    setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                    cornerRadius = dpToPx(8).toFloat()
                                             }

                                             setOnClickListener {
                                                 val fontId = if (font.isCustom) font.path else font.name
                                                 if (fontId != null) {
                                                     val usagePrefs = getSharedPreferences("font_usage_prefs", Context.MODE_PRIVATE)
                                                     val currentUsage = usagePrefs.getInt(fontId, 0)
                                                     usagePrefs.edit().putInt(fontId, currentUsage + 1).apply()
                                                 }

                                                 val et = activeEditText
                                                 if (et != null && et.selectionStart != et.selectionEnd) {
                                                     val fontPath = if (font.isCustom) font.path else font.name
                                                     applySpanToSelection(CustomTypefaceSpan(font.typeface ?: Typeface.DEFAULT, fontPath))
                                                 } else {
                                                     layer.typeface = font.typeface ?: Typeface.DEFAULT
                                                     layer.fontPath = if (font.isCustom) font.path else font.name
                                                     canvasView.invalidate()
                                                 }
                                                 showFontPicker(type, currentSearchQuery)
                                             }
                                         }

                                         val tvName = TextView(this@EditorActivity).apply {
                                             text = font.name
                                             if (font.typeface != null) typeface = font.typeface
                                             textSize = 16f
                                             setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                                             gravity = Gravity.CENTER_VERTICAL or Gravity.START
                                             maxLines = 1
                                             ellipsize = android.text.TextUtils.TruncateAt.END
                                             layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                                         }

                                         val btnStar = TextView(this@EditorActivity).apply {
                                             text = if (font.isFavorite) "★" else "☆"
                                             setTextColor(Color.YELLOW)
                                             textSize = 24f
                                             setPadding(16, 0, 0, 0)
                                             setOnClickListener {
                                                 FontManager.toggleFavorite(this@EditorActivity, font)
                                                 text = if (font.isFavorite) "★" else "☆"
                                                 if (type == "Favorite" && !font.isFavorite) loadTab("Favorite")
                                             }
                                         }

                                         itemLayout.addView(tvName)
                                         itemLayout.addView(btnStar)
                                         list.addView(itemLayout)
                                     }
                                     (parent as ViewGroup).removeView(this)
                                 }
                             }
                             list.addView(moreBtn)
                        }
                    }

                    renderFonts(currentSearchQuery)

                    searchInput.addTextChangedListener(object: TextWatcher {
                        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                             currentSearchQuery = s?.toString() ?: ""
                             renderFonts(currentSearchQuery)
                        }
                        override fun afterTextChanged(s: Editable?) {}
                    })
                }
            }
        }

        val categories = mutableListOf<String>()
        val prefs = getSharedPreferences("font_prefs", Context.MODE_PRIVATE)
        val categoryJson = prefs.getString("custom_font_categories", "[]") ?: "[]"
        try {
            val jsonArray = org.json.JSONArray(categoryJson)
            for (i in 0 until jsonArray.length()) {
                categories.add(jsonArray.getString(i))
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        val tabNames = mutableListOf("Standard", "My Font", "Favorite", "Store")
        tabNames.addAll(categories)

        tabsLayout.weightSum = tabNames.size.toFloat()
        for (name in tabNames) {
            val btn = TextView(this).apply {
                text = name
                gravity = Gravity.CENTER
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary))
                textSize = 14f
                setPadding(16, 12, 16, 12)
                minWidth = dpToPx(80)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    loadTab(name)
                }
            }
            tabsLayout.addView(btn)
            tabButtons.add(btn)
        }

        container.addView(tabsScroll)
        container.addView(contentContainer)

        val defaultTab = if (initialTab != null && tabNames.contains(initialTab)) {
            initialTab
        } else {
            // Find initial tab for current font
            val allFonts = FontManager.getStandardFonts(this) + FontManager.getCustomFonts(this)
            val currentFontItem = if (!layer.fontPath.isNullOrEmpty()) {
                FontManager.findMatchingFont(allFonts, layer.fontPath)
            } else {
                allFonts.find { f -> f.typeface == layer.typeface }
            }

            if (currentFontItem != null && currentFontItem.isCustom) {
                val fontPrefs = getSharedPreferences("font_prefs", Context.MODE_PRIVATE)
                val fontId = currentFontItem.path ?: currentFontItem.name
                val assigned = fontPrefs.getStringSet("font_categories_$fontId", emptySet()) ?: emptySet()
                val matchedCategory = categories.firstOrNull { assigned.contains(it) }
                matchedCategory ?: "My Font"
            } else {
                "Standard"
            }
        }

        loadTab(defaultTab)
    }

    // --- COLOR MENU ---
    private fun getActiveHighlightColor(layer: TextLayer): Int {
        val et = activeEditText
        val start = et?.selectionStart ?: -1
        val end = et?.selectionEnd ?: -1
        val actualStart = if (start != -1 && end != -1 && start != end) start else 0
        val actualEnd = if (start != -1 && end != -1 && start != end) end else et?.length() ?: 0
        val spans = et?.editableText?.getSpans(actualStart, actualEnd, android.text.style.BackgroundColorSpan::class.java)
            ?: layer.text.getSpans(0, layer.text.length, android.text.style.BackgroundColorSpan::class.java)
        return spans.firstOrNull()?.backgroundColor ?: Color.TRANSPARENT
    }

    private fun showColorPicker() {
        val container = prepareContainer()
        val layer = canvasView.getSelectedLayer() ?: return
        if (layer !is TextLayer && layer !is com.astral.typer.models.ShapeLayer && layer !is com.astral.typer.models.BrushLayer) return

        // Outer vertical ScrollView to prevent layout squeezing inside the fixed height panel
        val outerScroll = android.widget.ScrollView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val contentLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        if (layer is TextLayer) {
            contentLayout.addView(createInputView(layer, false))

            // 1. Text Color Section
            val tvTextColor = TextView(this).apply {
                text = "Text Color"
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                textSize = 12f
                setPadding(dpToPx(16), dpToPx(4), dpToPx(16), 0)
            }
            contentLayout.addView(tvTextColor)

            val scrollText = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
            }
            val listText = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dpToPx(16), dpToPx(4), dpToPx(16), dpToPx(4))
                gravity = Gravity.CENTER_VERTICAL
            }

            val btnEyedropperText = android.widget.ImageView(this).apply {
                setImageResource(R.drawable.ic_menu_eyedropper)
                setColorFilter(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appIconTint))
                setPadding(24, 16, 24, 16)
                background = GradientDrawable().apply {
                    setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                    setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                    cornerRadius = dpToPx(8).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(0, 0, 16, 0)
                }
                setOnClickListener {
                    canvasView.setEyedropperMode(true)
                    canvasView.onColorPickedListener = { color ->
                        val et = activeEditText
                        if (et != null && et.selectionStart != et.selectionEnd) {
                            applySpanToSelection(ForegroundColorSpan(color))
                        } else {
                            layer.color = color; layer.isGradient = false
                            canvasView.invalidate()
                        }
                        Toast.makeText(context, "Color Picked", Toast.LENGTH_SHORT).show()
                    }
                    Toast.makeText(context, "Tap canvas to pick", Toast.LENGTH_SHORT).show()
                }
            }
            listText.addView(btnEyedropperText)

            val btnPaletteText = android.widget.ImageView(this).apply {
                setImageResource(R.drawable.ic_menu_palette)
                setColorFilter(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appIconTint))
                setPadding(24, 16, 24, 16)
                background = GradientDrawable().apply {
                    setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                    setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                    cornerRadius = dpToPx(8).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(0, 0, 16, 0)
                }
                setOnClickListener {
                    ColorPickerHelper.showColorPickerDialog(this@EditorActivity, layer.color) { color ->
                        val et = activeEditText
                        if (et != null && et.selectionStart != et.selectionEnd) {
                            applySpanToSelection(ForegroundColorSpan(color))
                        } else {
                            layer.color = color; layer.isGradient = false
                            canvasView.invalidate()
                        }
                        showColorPicker()
                    }
                }
            }
            listText.addView(btnPaletteText)

            val paletteViewText = ColorPickerHelper.createPaletteView(
                this,
                { color ->
                    val et = activeEditText
                    if (et != null && et.selectionStart != et.selectionEnd) {
                        applySpanToSelection(ForegroundColorSpan(color))
                    } else {
                        val layerIsGradient = layer.isGradient
                        if (layer.color != color || layerIsGradient) {
                            layer.color = color; layer.isGradient = false
                            canvasView.invalidate()
                        }
                    }
                    showColorPicker()
                },
                null,
                layer.color
            )
            listText.addView(paletteViewText)
            scrollText.addView(listText)
            contentLayout.addView(scrollText)

            // 2. Highlight Color Section
            val tvHighlightColor = TextView(this).apply {
                text = "Highlight Color"
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                textSize = 12f
                setPadding(dpToPx(16), dpToPx(4), dpToPx(16), 0)
            }
            contentLayout.addView(tvHighlightColor)

            val scrollHighlight = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
            }
            val listHighlight = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dpToPx(16), dpToPx(4), dpToPx(16), dpToPx(4))
                gravity = Gravity.CENTER_VERTICAL
            }

            val btnEyedropperHighlight = android.widget.ImageView(this).apply {
                setImageResource(R.drawable.ic_menu_eyedropper)
                setColorFilter(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appIconTint))
                setPadding(24, 16, 24, 16)
                background = GradientDrawable().apply {
                    setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                    setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                    cornerRadius = dpToPx(8).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(0, 0, 16, 0)
                }
                setOnClickListener {
                    canvasView.setEyedropperMode(true)
                    canvasView.onColorPickedListener = { color ->
                        val et = activeEditText
                        if (et != null) {
                            applySpanToSelection(android.text.style.BackgroundColorSpan(color))
                        }
                        Toast.makeText(context, "Highlight Color Picked", Toast.LENGTH_SHORT).show()
                    }
                    Toast.makeText(context, "Tap canvas to pick", Toast.LENGTH_SHORT).show()
                }
            }
            listHighlight.addView(btnEyedropperHighlight)

            val btnPaletteHighlight = android.widget.ImageView(this).apply {
                setImageResource(R.drawable.ic_menu_palette)
                setColorFilter(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appIconTint))
                setPadding(24, 16, 24, 16)
                background = GradientDrawable().apply {
                    setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                    setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                    cornerRadius = dpToPx(8).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(0, 0, 16, 0)
                }
                setOnClickListener {
                    val currentHighlightColor = getActiveHighlightColor(layer)
                    ColorPickerHelper.showColorPickerDialog(this@EditorActivity, currentHighlightColor) { color ->
                        val et = activeEditText
                        if (et != null) {
                            applySpanToSelection(android.text.style.BackgroundColorSpan(color))
                        }
                        showColorPicker()
                    }
                }
            }
            listHighlight.addView(btnPaletteHighlight)

            val btnNoHighlight = TextView(this).apply {
                text = "None"
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                textSize = 12f
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor)); setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                    setStroke(dpToPx(1), Color.RED)
                    cornerRadius = dpToPx(8).toFloat()
                }
                setPadding(dpToPx(12), dpToPx(8), dpToPx(12), dpToPx(8))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dpToPx(40)).apply {
                    setMargins(0, 0, dpToPx(16), 0)
                }
                setOnClickListener {
                    val et = activeEditText
                    if (et != null) {
                        applySpanToSelection(android.text.style.BackgroundColorSpan(Color.TRANSPARENT))
                    }
                    showColorPicker()
                }
            }
            listHighlight.addView(btnNoHighlight)

            val currentHighlightColor = getActiveHighlightColor(layer)
            val paletteViewHighlight = ColorPickerHelper.createPaletteView(
                this,
                { color ->
                    val et = activeEditText
                    if (et != null) {
                        applySpanToSelection(android.text.style.BackgroundColorSpan(color))
                    }
                    showColorPicker()
                },
                null,
                currentHighlightColor
            )
            listHighlight.addView(paletteViewHighlight)
            scrollHighlight.addView(listHighlight)
            contentLayout.addView(scrollHighlight)

            if (currentHighlightColor != Color.TRANSPARENT) {
                val highlightOptionsLayout = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dpToPx(16), dpToPx(8), dpToPx(16), dpToPx(8))
                }

                // Highlight Corner Radius (plus-minus control)
                val cornerRow = createControl("Highlight Corner Radius", "${layer.highlightCornerRadius.toInt()}", "VAL_HIGHLIGHT_CORNER",
                    onMinus = {
                        val current = (layer.highlightCornerRadius - 1f).coerceAtLeast(0f)
                        layer.highlightCornerRadius = current
                        canvasView.invalidate()
                        highlightOptionsLayout.findViewWithTag<TextView>("VAL_HIGHLIGHT_CORNER")?.text = "${current.toInt()}"
                    },
                    onPlus = {
                        val current = layer.highlightCornerRadius + 1f
                        layer.highlightCornerRadius = current
                        canvasView.invalidate()
                        highlightOptionsLayout.findViewWithTag<TextView>("VAL_HIGHLIGHT_CORNER")?.text = "${current.toInt()}"
                    }
                )
                highlightOptionsLayout.addView(cornerRow)

                // Highlight Padding Top
                val padTopRow = createControl("Padding Top", "${layer.highlightPaddingTop.toInt()}", "VAL_HIGHLIGHT_PAD_TOP",
                    onMinus = {
                        val current = (layer.highlightPaddingTop - 1f).coerceAtLeast(0f)
                        layer.highlightPaddingTop = current
                        canvasView.invalidate()
                        highlightOptionsLayout.findViewWithTag<TextView>("VAL_HIGHLIGHT_PAD_TOP")?.text = "${current.toInt()}"
                    },
                    onPlus = {
                        val current = layer.highlightPaddingTop + 1f
                        layer.highlightPaddingTop = current
                        canvasView.invalidate()
                        highlightOptionsLayout.findViewWithTag<TextView>("VAL_HIGHLIGHT_PAD_TOP")?.text = "${current.toInt()}"
                    }
                )
                highlightOptionsLayout.addView(padTopRow)

                // Highlight Padding Right
                val padRightRow = createControl("Padding Right", "${layer.highlightPaddingRight.toInt()}", "VAL_HIGHLIGHT_PAD_RIGHT",
                    onMinus = {
                        val current = (layer.highlightPaddingRight - 1f).coerceAtLeast(0f)
                        layer.highlightPaddingRight = current
                        canvasView.invalidate()
                        highlightOptionsLayout.findViewWithTag<TextView>("VAL_HIGHLIGHT_PAD_RIGHT")?.text = "${current.toInt()}"
                    },
                    onPlus = {
                        val current = layer.highlightPaddingRight + 1f
                        layer.highlightPaddingRight = current
                        canvasView.invalidate()
                        highlightOptionsLayout.findViewWithTag<TextView>("VAL_HIGHLIGHT_PAD_RIGHT")?.text = "${current.toInt()}"
                    }
                )
                highlightOptionsLayout.addView(padRightRow)

                // Highlight Padding Bottom
                val padBottomRow = createControl("Padding Bottom", "${layer.highlightPaddingBottom.toInt()}", "VAL_HIGHLIGHT_PAD_BOTTOM",
                    onMinus = {
                        val current = (layer.highlightPaddingBottom - 1f).coerceAtLeast(0f)
                        layer.highlightPaddingBottom = current
                        canvasView.invalidate()
                        highlightOptionsLayout.findViewWithTag<TextView>("VAL_HIGHLIGHT_PAD_BOTTOM")?.text = "${current.toInt()}"
                    },
                    onPlus = {
                        val current = layer.highlightPaddingBottom + 1f
                        layer.highlightPaddingBottom = current
                        canvasView.invalidate()
                        highlightOptionsLayout.findViewWithTag<TextView>("VAL_HIGHLIGHT_PAD_BOTTOM")?.text = "${current.toInt()}"
                    }
                )
                highlightOptionsLayout.addView(padBottomRow)

                // Highlight Padding Left
                val padLeftRow = createControl("Padding Left", "${layer.highlightPaddingLeft.toInt()}", "VAL_HIGHLIGHT_PAD_LEFT",
                    onMinus = {
                        val current = (layer.highlightPaddingLeft - 1f).coerceAtLeast(0f)
                        layer.highlightPaddingLeft = current
                        canvasView.invalidate()
                        highlightOptionsLayout.findViewWithTag<TextView>("VAL_HIGHLIGHT_PAD_LEFT")?.text = "${current.toInt()}"
                    },
                    onPlus = {
                        val current = layer.highlightPaddingLeft + 1f
                        layer.highlightPaddingLeft = current
                        canvasView.invalidate()
                        highlightOptionsLayout.findViewWithTag<TextView>("VAL_HIGHLIGHT_PAD_LEFT")?.text = "${current.toInt()}"
                    }
                )
                highlightOptionsLayout.addView(padLeftRow)

                contentLayout.addView(highlightOptionsLayout)
            }

        } else {
            val scroll = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
            }
            val list = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dpToPx(16), dpToPx(16), dpToPx(16), dpToPx(16))
                gravity = Gravity.CENTER_VERTICAL
            }

            val btnEyedropper = android.widget.ImageView(this).apply {
                setImageResource(R.drawable.ic_menu_eyedropper)
                setColorFilter(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appIconTint))
                setPadding(24, 16, 24, 16)
                background = GradientDrawable().apply {
                    setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                    setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                    cornerRadius = dpToPx(8).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(0, 0, 16, 0)
                }
                setOnClickListener {
                    canvasView.setEyedropperMode(true)
                    canvasView.onColorPickedListener = { color ->
                        if (layer is com.astral.typer.models.ShapeLayer) {
                            layer.color = color; layer.isGradient = false
                        } else if (layer is com.astral.typer.models.BrushLayer) {
                            layer.brushColor = color; layer.isGradient = false
                        }
                        canvasView.invalidate()
                        Toast.makeText(context, "Color Picked", Toast.LENGTH_SHORT).show()
                    }
                    Toast.makeText(context, "Tap canvas to pick", Toast.LENGTH_SHORT).show()
                }
            }
            list.addView(btnEyedropper)

            val btnPalette = android.widget.ImageView(this).apply {
                setImageResource(R.drawable.ic_menu_palette)
                setColorFilter(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appIconTint))
                setPadding(24, 16, 24, 16)
                background = GradientDrawable().apply {
                    setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                    setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                    cornerRadius = dpToPx(8).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(0, 0, 16, 0)
                }
                setOnClickListener {
                    val layerColor = if (layer is com.astral.typer.models.ShapeLayer) layer.color else if (layer is com.astral.typer.models.BrushLayer) layer.brushColor else Color.BLACK
                    ColorPickerHelper.showColorPickerDialog(this@EditorActivity, layerColor) { color ->
                        if (layer is com.astral.typer.models.ShapeLayer) {
                            layer.color = color; layer.isGradient = false
                        } else if (layer is com.astral.typer.models.BrushLayer) {
                            layer.brushColor = color; layer.isGradient = false
                        }
                        canvasView.invalidate()
                        showColorPicker()
                    }
                }
            }
            list.addView(btnPalette)

            val layerColor = if (layer is com.astral.typer.models.ShapeLayer) layer.color else if (layer is com.astral.typer.models.BrushLayer) layer.brushColor else 0
            val paletteView = ColorPickerHelper.createPaletteView(
                this,
                { color ->
                    if (layer is com.astral.typer.models.ShapeLayer) {
                        layer.color = color; layer.isGradient = false
                    } else if (layer is com.astral.typer.models.BrushLayer) {
                        layer.brushColor = color; layer.isGradient = false
                    }
                    canvasView.invalidate()
                    showColorPicker()
                },
                null,
                layerColor
            )
            list.addView(paletteView)

            scroll.addView(list)
            contentLayout.addView(scroll)
        }

        outerScroll.addView(contentLayout)
        container.addView(outerScroll)
    }

    private fun showBrushMenu() {
        val container = prepareContainer()
        val layer = canvasView.getSelectedLayer() as? com.astral.typer.models.BrushLayer ?: return

        // Outer vertical scroll
        val scroll = android.widget.ScrollView(this).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        val mainLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setPadding(16, 8, 16, 8)
        }

        // 1. Horizontal list of brushes
        val brushesLabel = TextView(this).apply {
            text = "Choose Brush"
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            textSize = 12f
            setPadding(0, 0, 0, 4)
        }
        mainLayout.addView(brushesLabel)

        // Structure of a brush item
        data class UIBrushItem(
            val id: String, // e.g. "classic/pencil.myb"
            val category: String, // e.g. "classic"
            val fileName: String, // e.g. "pencil.myb"
            val name: String, // e.g. "pencil"
            val displayName: String // e.g. "Pencil"
        )

        fun getBrushesForCategory(category: String): List<UIBrushItem> {
            val assets = this.assets
            val files = assets.list("brushes/$category") ?: emptyArray()
            val mybFiles = files.filter { it.endsWith(".myb") && !it.contains("ink_eraser") }.sorted().toMutableList()

            // 1. "Untuk brushlayer, Karena defaultnya adalah pencil.myb maka taruh pencil.myb di grid paling kiri."
            if (category == "classic") {
                val pencilIndex = mybFiles.indexOf("pencil.myb")
                if (pencilIndex != -1) {
                    mybFiles.removeAt(pencilIndex)
                    mybFiles.add(0, "pencil.myb")
                }
            }

            return mybFiles.map { fileName ->
                val name = fileName.substringBeforeLast(".")
                val displayName = name.replace("_", " ").replace("+", " & ").replaceFirstChar {
                    if (it.isLowerCase()) it.titlecase(java.util.Locale.getDefault()) else it.toString()
                }
                UIBrushItem(
                    id = "$category/$fileName",
                    category = category,
                    fileName = fileName,
                    name = name,
                    displayName = displayName
                )
            }
        }

        // Preload all brushes across categories
        val categoriesList = listOf("classic", "Dieterle", "deevad", "experimental", "kaerhon_v1", "ramon", "tanda")
        val allBrushes = mutableListOf<UIBrushItem>()
        for (cat in categoriesList) {
            allBrushes.addAll(getBrushesForCategory(cat))
        }

        // Determine initial category tab based on currently active brush
        val activeBrushItem = allBrushes.find { it.name == layer.brushName }
        var currentTab = "Classic"
        if (activeBrushItem != null) {
            currentTab = when (activeBrushItem.category) {
                "classic" -> "Classic"
                "Dieterle" -> "Dieterle"
                "deevad" -> "Deevad"
                "experimental" -> "Experimental"
                "kaerhon_v1" -> "Kaerhon v1"
                "ramon" -> "Ramon"
                "tanda" -> "Tanda"
                else -> "Classic"
            }
        }

        // Horizontal Category Tab layout
        val tabsScroll = android.widget.HorizontalScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 8
            }
            isFillViewport = true
            isHorizontalScrollBarEnabled = false
        }

        val tabsLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        val tabNames = listOf("Classic", "Dieterle", "Deevad", "Experimental", "Kaerhon v1", "Ramon", "Tanda", "Favorite")
        val tabButtons = mutableListOf<TextView>()

        fun updateTabStyles() {
            for (btn in tabButtons) {
                if (btn.tag == currentTab) {
                    btn.setTextColor(Color.YELLOW)
                    btn.setTypeface(null, Typeface.BOLD)
                    btn.post { tabsScroll.smoothScrollTo(btn.left, 0) }
                } else {
                    btn.setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary))
                    btn.setTypeface(null, Typeface.NORMAL)
                }
            }
        }

        val brushScroll = android.widget.HorizontalScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 8
            }
            isFillViewport = true
        }

        val brushListLayout = GridLayout(this).apply {
            rowCount = 2
            orientation = GridLayout.HORIZONTAL
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        val itemViews = mutableListOf<Pair<String, android.widget.RelativeLayout>>()

        fun selectBrushItem(selectedName: String) {
            var selectedView: View? = null
            for ((name, itemView) in itemViews) {
                if (name == selectedName) {
                    itemView.background = android.graphics.drawable.GradientDrawable().apply {
                        setColor(Color.parseColor("#666666"))
                        setStroke(dpToPx(2), Color.CYAN)
                        cornerRadius = dpToPx(4).toFloat()
                    }
                    selectedView = itemView
                } else {
                    itemView.background = android.graphics.drawable.GradientDrawable().apply {
                        setColor(Color.TRANSPARENT)
                        cornerRadius = dpToPx(4).toFloat()
                    }
                }
            }
            if (selectedView != null) {
                selectedView.post {
                    brushScroll.smoothScrollTo(selectedView.left, 0)
                }
            }
        }

        // Declare seekbars so they can be accessed inside callbacks
        var sizeSliderBar: SeekBar? = null
        var sizeLabel: TextView? = null
        var hardnessSliderBar: SeekBar? = null
        var hardnessLabel: TextView? = null
        var opacitySliderBar: SeekBar? = null
        var opacityLabel: TextView? = null
        var slowTrackingSliderBar: SeekBar? = null
        var slowTrackingLabel: TextView? = null
        var brushCorrectionSliderBar: SeekBar? = null
        var brushCorrectionLabel: TextView? = null

        fun loadTabBrushes() {
            brushListLayout.removeAllViews()
            itemViews.clear()

            val displayedBrushes = if (currentTab == "Favorite") {
                allBrushes.filter { com.astral.typer.utils.MyPaintBrushHelper.isBrushFavorite(this@EditorActivity, it.id) }
            } else {
                val catDir = when (currentTab) {
                    "Classic" -> "classic"
                    "Dieterle" -> "Dieterle"
                    "Deevad" -> "deevad"
                    "Experimental" -> "experimental"
                    "Kaerhon v1" -> "kaerhon_v1"
                    "Ramon" -> "ramon"
                    "Tanda" -> "tanda"
                    else -> "classic"
                }
                allBrushes.filter { it.category == catDir }
            }

            for (brushItem in displayedBrushes) {
                val name = brushItem.name
                val category = brushItem.category
                val fileName = brushItem.fileName
                val displayName = brushItem.displayName

                val itemView = android.widget.RelativeLayout(this@EditorActivity).apply {
                    setPadding(6, 6, 6, 6)
                    background = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = dpToPx(4).toFloat()
                    }
                    layoutParams = LinearLayout.LayoutParams(dpToPx(80), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        rightMargin = dpToPx(8)
                    }
                }

                // Vertical Content layout (Thumbnail + Name)
                val contentLayout = LinearLayout(this@EditorActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    layoutParams = android.widget.RelativeLayout.LayoutParams(android.widget.RelativeLayout.LayoutParams.MATCH_PARENT, android.widget.RelativeLayout.LayoutParams.WRAP_CONTENT)
                }

                // Thumbnail
                val ivThumbnail = ImageView(this@EditorActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(dpToPx(50), dpToPx(50))
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                }
                val prevPath = "brushes/$category/${name}_prev.png"
                try {
                    val stream = assets.open(prevPath)
                    val bmp = BitmapFactory.decodeStream(stream)
                    ivThumbnail.setImageBitmap(bmp)
                } catch (e: Exception) {
                    ivThumbnail.setImageResource(R.drawable.ic_brush)
                    ivThumbnail.setColorFilter(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appIconTint))
                }

                // Name
                val tvName = TextView(this@EditorActivity).apply {
                    text = displayName
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                    textSize = 10f
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = 4
                    }
                }

                contentLayout.addView(ivThumbnail)
                contentLayout.addView(tvName)
                itemView.addView(contentLayout)

                // Favorite Star
                val btnStar = TextView(this@EditorActivity).apply {
                    text = if (com.astral.typer.utils.MyPaintBrushHelper.isBrushFavorite(this@EditorActivity, brushItem.id)) "★" else "☆"
                    setTextColor(Color.YELLOW)
                    textSize = 14f
                    setPadding(4, 4, 4, 4)
                    layoutParams = android.widget.RelativeLayout.LayoutParams(android.widget.RelativeLayout.LayoutParams.WRAP_CONTENT, android.widget.RelativeLayout.LayoutParams.WRAP_CONTENT).apply {
                        addRule(android.widget.RelativeLayout.ALIGN_PARENT_TOP)
                        addRule(android.widget.RelativeLayout.ALIGN_PARENT_RIGHT)
                    }
                    setOnClickListener {
                        com.astral.typer.utils.MyPaintBrushHelper.toggleBrushFavorite(this@EditorActivity, brushItem.id)
                        val isFav = com.astral.typer.utils.MyPaintBrushHelper.isBrushFavorite(this@EditorActivity, brushItem.id)
                        text = if (isFav) "★" else "☆"
                        if (currentTab == "Favorite") {
                            loadTabBrushes()
                        }
                    }
                }
                itemView.addView(btnStar)

                itemView.setOnClickListener {
                    // Load preset settings
                    val assetPath = "brushes/$category/$fileName"
                    val preset = com.astral.typer.utils.MyPaintBrushHelper.loadPreset(this@EditorActivity, assetPath)
                    layer.activePreset = preset
                    layer.brushName = preset.name

                    // Map presets to layer defaults
                    layer.brushOpacity = (preset.opaque * 255).toInt().coerceIn(0, 255)
                    layer.brushHardness = preset.hardness.coerceIn(0f, 1f)
                    val mappedSize = (Math.exp(preset.radiusLog.toDouble()).toFloat() * 15f).coerceIn(2f, 200f)
                    layer.brushSize = mappedSize

                    layer.brushDabsPerActualRadius = preset.dabsPerActualRadius
                    layer.brushDabsPerBasicRadius = preset.dabsPerBasicRadius
                    layer.brushDabsPerSecond = preset.dabsPerSecond
                    layer.brushOffsetByRandom = preset.offsetByRandom
                    layer.brushRadiusByRandom = preset.radiusByRandom
                    layer.brushEllipticalDabRatio = preset.ellipticalDabRatio
                    layer.brushEllipticalDabAngle = preset.ellipticalDabAngle
                    layer.brushSmudge = preset.smudge
                    layer.brushSmudgeLength = preset.smudgeLength
                    layer.brushSlowTracking = preset.slowTracking

                    // Update UI sliders
                    sizeSliderBar?.progress = layer.brushSize.toInt()
                    sizeLabel?.text = "Size: ${layer.brushSize.toInt()} px"

                    hardnessSliderBar?.progress = (layer.brushHardness * 100).toInt()
                    hardnessLabel?.text = "Hardness: ${(layer.brushHardness * 100).toInt()}%"

                    opacitySliderBar?.progress = layer.brushOpacity
                    opacityLabel?.text = "Opacity: ${(layer.brushOpacity * 100 / 255).toInt()}%"

                    slowTrackingSliderBar?.progress = (layer.brushSlowTracking * 10).toInt()
                    slowTrackingLabel?.text = "Slow Tracking: ${String.format(java.util.Locale.US, "%.1f", layer.brushSlowTracking)}"

                    brushCorrectionSliderBar?.progress = layer.brushCorrection.coerceIn(0, 10)
                    brushCorrectionLabel?.text = "Brush Correction: ${layer.brushCorrection}"

                    selectBrushItem(name)
                    canvasView.invalidate()
                }

                brushListLayout.addView(itemView)
                itemViews.add(Pair(name, itemView))
            }

            selectBrushItem(layer.brushName)
        }

        // Build Tab Buttons
        for (name in tabNames) {
            val btn = TextView(this).apply {
                text = name
                gravity = Gravity.CENTER
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary))
                textSize = 12f
                setPadding(12, 12, 12, 12)
                tag = name
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                setOnClickListener {
                    currentTab = name
                    updateTabStyles()
                    loadTabBrushes()
                }
            }
            tabsLayout.addView(btn)
            tabButtons.add(btn)
        }
        tabsScroll.addView(tabsLayout)
        mainLayout.addView(tabsScroll)

        // Initialize and load default state
        updateTabStyles()
        loadTabBrushes()

        brushScroll.addView(brushListLayout)
        mainLayout.addView(brushScroll)

        // 2. Brush Size Slider
        val sizeContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = 8
            }
        }
        sizeLabel = TextView(this).apply {
            text = "Size: ${layer.brushSize.toInt()} px"
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(dpToPx(100), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        sizeSliderBar = SeekBar(this).apply {
            max = 200
            progress = layer.brushSize.toInt()
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val p = progress.coerceAtLeast(1)
                    layer.brushSize = p.toFloat()
                    sizeLabel?.text = "Size: $p px"
                    canvasView.invalidate()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        val btnMinusSize = TextView(this).apply {
            text = "−"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            background = androidx.core.content.ContextCompat.getDrawable(this@EditorActivity, R.drawable.bg_button_dynamic)
            val btnSize = dpToPx(28)
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize)
            setOnClickListener { if (sizeSliderBar!!.progress > 0) sizeSliderBar!!.progress -= 1 }
        }
        val btnPlusSize = TextView(this).apply {
            text = "+"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            background = androidx.core.content.ContextCompat.getDrawable(this@EditorActivity, R.drawable.bg_button_dynamic)
            val btnSize = dpToPx(28)
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize)
            setOnClickListener { if (sizeSliderBar!!.progress < sizeSliderBar!!.max) sizeSliderBar!!.progress += 1 }
        }
        sizeContainer.addView(sizeLabel)
        sizeContainer.addView(btnMinusSize)
        sizeContainer.addView(sizeSliderBar)
        sizeContainer.addView(btnPlusSize)
        mainLayout.addView(sizeContainer)

        // 3. Hardness Slider
        val hardnessContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = 8
            }
        }
        hardnessLabel = TextView(this).apply {
            text = "Hardness: ${(layer.brushHardness * 100).toInt()}%"
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(dpToPx(100), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        hardnessSliderBar = SeekBar(this).apply {
            max = 100
            progress = (layer.brushHardness * 100).toInt()
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    layer.brushHardness = progress / 100f
                    hardnessLabel?.text = "Hardness: $progress%"
                    canvasView.invalidate()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        val btnMinusHardness = TextView(this).apply {
            text = "−"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            background = androidx.core.content.ContextCompat.getDrawable(this@EditorActivity, R.drawable.bg_button_dynamic)
            val btnSize = dpToPx(28)
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize)
            setOnClickListener { if (hardnessSliderBar!!.progress > 0) hardnessSliderBar!!.progress -= 1 }
        }
        val btnPlusHardness = TextView(this).apply {
            text = "+"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            background = androidx.core.content.ContextCompat.getDrawable(this@EditorActivity, R.drawable.bg_button_dynamic)
            val btnSize = dpToPx(28)
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize)
            setOnClickListener { if (hardnessSliderBar!!.progress < hardnessSliderBar!!.max) hardnessSliderBar!!.progress += 1 }
        }
        hardnessContainer.addView(hardnessLabel)
        hardnessContainer.addView(btnMinusHardness)
        hardnessContainer.addView(hardnessSliderBar)
        hardnessContainer.addView(btnPlusHardness)
        mainLayout.addView(hardnessContainer)

        // 4. Opacity Slider
        val opacityContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = 8
            }
        }
        opacityLabel = TextView(this).apply {
            text = "Opacity: ${(layer.brushOpacity * 100 / 255).toInt()}%"
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(dpToPx(100), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        opacitySliderBar = SeekBar(this).apply {
            max = 255
            progress = layer.brushOpacity
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    layer.brushOpacity = progress
                    opacityLabel?.text = "Opacity: ${(progress * 100 / 255).toInt()}%"
                    canvasView.invalidate()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        val btnMinusOpacity = TextView(this).apply {
            text = "−"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            background = androidx.core.content.ContextCompat.getDrawable(this@EditorActivity, R.drawable.bg_button_dynamic)
            val btnSize = dpToPx(28)
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize)
            setOnClickListener { if (opacitySliderBar!!.progress > 0) opacitySliderBar!!.progress -= 1 }
        }
        val btnPlusOpacity = TextView(this).apply {
            text = "+"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            background = androidx.core.content.ContextCompat.getDrawable(this@EditorActivity, R.drawable.bg_button_dynamic)
            val btnSize = dpToPx(28)
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize)
            setOnClickListener { if (opacitySliderBar!!.progress < opacitySliderBar!!.max) opacitySliderBar!!.progress += 1 }
        }
        opacityContainer.addView(opacityLabel)
        opacityContainer.addView(btnMinusOpacity)
        opacityContainer.addView(opacitySliderBar)
        opacityContainer.addView(btnPlusOpacity)
        mainLayout.addView(opacityContainer)

        // 5. Slow Tracking Slider
        val slowTrackingContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = 8
            }
        }
        slowTrackingLabel = TextView(this).apply {
            text = "Slow Tracking: ${String.format(java.util.Locale.US, "%.1f", layer.brushSlowTracking)}"
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(dpToPx(100), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        slowTrackingSliderBar = SeekBar(this).apply {
            max = 100
            progress = (layer.brushSlowTracking * 10).toInt()
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    layer.brushSlowTracking = progress / 10f
                    slowTrackingLabel?.text = "Slow Tracking: ${String.format(java.util.Locale.US, "%.1f", layer.brushSlowTracking)}"
                    canvasView.invalidate()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        val btnMinusSlowTracking = TextView(this).apply {
            text = "−"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            background = androidx.core.content.ContextCompat.getDrawable(this@EditorActivity, R.drawable.bg_button_dynamic)
            val btnSize = dpToPx(28)
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize)
            setOnClickListener { if (slowTrackingSliderBar!!.progress > 0) slowTrackingSliderBar!!.progress -= 1 }
        }
        val btnPlusSlowTracking = TextView(this).apply {
            text = "+"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            background = androidx.core.content.ContextCompat.getDrawable(this@EditorActivity, R.drawable.bg_button_dynamic)
            val btnSize = dpToPx(28)
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize)
            setOnClickListener { if (slowTrackingSliderBar!!.progress < slowTrackingSliderBar!!.max) slowTrackingSliderBar!!.progress += 1 }
        }
        slowTrackingContainer.addView(slowTrackingLabel)
        slowTrackingContainer.addView(btnMinusSlowTracking)
        slowTrackingContainer.addView(slowTrackingSliderBar)
        slowTrackingContainer.addView(btnPlusSlowTracking)
        mainLayout.addView(slowTrackingContainer)

        // 6. Brush Correction Slider (10 levels from 0 to 10)
        val brushCorrectionContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = 8
            }
        }
        brushCorrectionLabel = TextView(this).apply {
            text = "Brush Correction: ${layer.brushCorrection}"
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(dpToPx(100), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        brushCorrectionSliderBar = SeekBar(this).apply {
            max = 10
            progress = layer.brushCorrection.coerceIn(0, 10)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val level = progress.coerceIn(0, 10)
                    layer.brushCorrection = level
                    brushCorrectionLabel?.text = "Brush Correction: $level"
                    layer.reapplyLastStrokeWithCorrection(level)
                    canvasView.invalidate()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        val btnMinusBrushCorrection = TextView(this).apply {
            text = "−"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            background = androidx.core.content.ContextCompat.getDrawable(this@EditorActivity, R.drawable.bg_button_dynamic)
            val btnSize = dpToPx(28)
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize)
            setOnClickListener { if (brushCorrectionSliderBar!!.progress > 0) brushCorrectionSliderBar!!.progress -= 1 }
        }
        val btnPlusBrushCorrection = TextView(this).apply {
            text = "+"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            background = androidx.core.content.ContextCompat.getDrawable(this@EditorActivity, R.drawable.bg_button_dynamic)
            val btnSize = dpToPx(28)
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize)
            setOnClickListener { if (brushCorrectionSliderBar!!.progress < brushCorrectionSliderBar!!.max) brushCorrectionSliderBar!!.progress += 1 }
        }
        brushCorrectionContainer.addView(brushCorrectionLabel)
        brushCorrectionContainer.addView(btnMinusBrushCorrection)
        brushCorrectionContainer.addView(brushCorrectionSliderBar)
        brushCorrectionContainer.addView(btnPlusBrushCorrection)
        mainLayout.addView(brushCorrectionContainer)

        scroll.addView(mainLayout)
        container.addView(scroll)
    }

    // --- FORMAT MENU ---
    private fun showFormatMenu() {
        val container = prepareContainer()
        val layer = canvasView.getSelectedLayer() as? TextLayer ?: return

        container.addView(createInputView(layer, false))

        // Tabs
        val tabsLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = 4f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dpToPx(8), 0, dpToPx(8)) }
        }

        val contentContainer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // Fix: Wrap Formatting View in ScrollView
        val formattingView = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(createFormattingTab(layer))
        }

        // Fix: Wrap Size View in ScrollView
        val sizeView = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(createSizeTab(layer))
        }

        val transformView = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(createTransformTab(layer))
        }

        val reshapeView = HorizontalScrollView(this).apply {
            tag = "RESHAPE_SCROLL_CONTAINER"
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
        }

        val tabButtons = mutableListOf<TextView>()

        fun selectTab(index: Int) {
            contentContainer.removeAllViews()
            when (index) {
                0 -> contentContainer.addView(formattingView)
                1 -> contentContainer.addView(sizeView)
                2 -> contentContainer.addView(transformView)
                3 -> {
                    // Lazy-load view Reshape agar ringan dan selalu sinkron dengan state terbaru layer
                    reshapeView.removeAllViews()
                    reshapeView.addView(createReshapeTab(layer))
                    contentContainer.addView(reshapeView)
                }
            }

            tabButtons.forEachIndexed { i, btn ->
                if (i == index) {
                    btn.setTextColor(Color.CYAN)
                    btn.alpha = 1.0f
                } else {
                    btn.setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                    btn.alpha = 0.7f
                }
            }
        }

        val btnFormat = TextView(this).apply {
            text = "Formatting"
            gravity = Gravity.CENTER
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            textSize = 13f
            setPadding(8, 16, 8, 16)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { selectTab(0) }
        }

        val btnSize = TextView(this).apply {
            text = "Size"
            gravity = Gravity.CENTER
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            textSize = 13f
            setPadding(8, 16, 8, 16)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { selectTab(1) }
        }

        val btnTransform = TextView(this).apply {
            text = "Transform"
            gravity = Gravity.CENTER
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            textSize = 13f
            setPadding(8, 16, 8, 16)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { selectTab(2) }
        }

        val btnReshape = TextView(this).apply {
            text = "Reshape"
            tag = "RESHAPE_TAB_BTN"
            gravity = Gravity.CENTER
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            textSize = 13f
            setPadding(8, 16, 8, 16)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { selectTab(3) }
        }

        tabButtons.add(btnFormat)
        tabButtons.add(btnSize)
        tabButtons.add(btnTransform)
        tabButtons.add(btnReshape)

        tabsLayout.addView(btnFormat)
        tabsLayout.addView(btnSize)
        tabsLayout.addView(btnTransform)
        tabsLayout.addView(btnReshape)
        container.addView(tabsLayout)
        container.addView(contentContainer)

        selectTab(0) // Default
    }

    private fun createReshapeTab(layer: TextLayer): View {
        val layout = LinearLayout(this).apply {
            tag = "RESHAPE_CARDS_LAYOUT"
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpToPx(12), dpToPx(4), dpToPx(12), dpToPx(4))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        populateReshapeCards(layout, layer)
        return layout
    }

    private fun populateReshapeCards(layout: LinearLayout, layer: TextLayer) {
        layout.removeAllViews()

        val rawText = layer.text.toString().trim()
        if (rawText.isEmpty()) {
            val emptyTv = TextView(this).apply {
                text = "Teks kosong."
                textSize = 12f
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary))
                gravity = Gravity.CENTER
                setPadding(dpToPx(16), 0, dpToPx(16), 0)
            }
            layout.addView(emptyTv)
            return
        }

        val currentW = (layer.boxWidth ?: layer.getWidth()).coerceAtLeast(80f)
        val currentH = layer.getHeight().coerceAtLeast(80f)

        val basePaint = android.text.TextPaint().apply {
            textSize = layer.fontSize
            typeface = layer.typeface
            letterSpacing = layer.letterSpacing
        }

        val cached = layer.cachedReshapeVariants
        val variants = if (cached != null && cached.isNotEmpty()) {
            cached
        } else {
            val generated = com.astral.typer.utils.TyperLayoutSolver.generateReshapeVariants(
                rawText = rawText,
                currentWidth = currentW,
                currentHeight = currentH,
                isOval = layer.isOval,
                basePaint = basePaint,
                minScale = 0.20f
            )
            layer.cachedReshapeVariants = generated
            layer.reshapeCachedForWidth = layer.boxWidth
            generated
        }

        if (variants.isEmpty()) {
            val noVariantsTv = TextView(this).apply {
                text = "Tidak ada variasi."
                textSize = 12f
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary))
                gravity = Gravity.CENTER
                setPadding(dpToPx(16), 0, dpToPx(16), 0)
            }
            layout.addView(noVariantsTv)
            return
        }

        val currentFormatted = layer.text.toString()

        variants.forEach { variant ->
            val isCurrent = currentFormatted == variant.formattedText

            // Card murni thumbnail preview horizontal yang kompak untuk tinggi 180dp
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                val cardWidth = dpToPx(120)
                val cardHeight = dpToPx(95)
                layoutParams = LinearLayout.LayoutParams(cardWidth, cardHeight).apply {
                    setMargins(dpToPx(4), dpToPx(2), dpToPx(4), dpToPx(2))
                }
                setPadding(dpToPx(6), dpToPx(6), dpToPx(6), dpToPx(6))

                background = GradientDrawable().apply {
                    setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                    cornerRadius = dpToPx(6).toFloat()
                    if (isCurrent) {
                        setStroke(dpToPx(2), Color.CYAN)
                    } else {
                        setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                    }
                }
                isClickable = true
                isFocusable = true
            }

            // Preview Teks: Tampilkan seluruh baris teks di dalam thumbnail card secara rapi
            val previewContainer = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dpToPx(4), dpToPx(4), dpToPx(4), dpToPx(4))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }

            val lines = variant.formattedText.split("\n")
            val maxLineLen = lines.maxOfOrNull { it.length } ?: 1
            // Font size thumbnail dinamis agar seluruh teks muat
            val previewFontSize = when {
                maxLineLen > 35 -> 8f
                maxLineLen > 24 -> 9f
                maxLineLen > 15 -> 10f
                else -> 11f
            }

            val availableWidthPx = dpToPx(100).toFloat()
            val availableHeightPx = dpToPx(75).toFloat()
            val measurePaint = android.text.TextPaint().apply {
                typeface = layer.typeface
                letterSpacing = layer.letterSpacing
            }

            var calculatedFontSize = previewFontSize
            var foundFit = false
            var testFs = previewFontSize
            while (testFs >= 4f) {
                measurePaint.textSize = (dpToPx(testFs.toInt())).toFloat().coerceAtLeast(testFs)
                val maxW = lines.maxOfOrNull { line -> measurePaint.measureText(line) } ?: 0f
                val fontMetrics = measurePaint.fontMetrics
                val lineH = (fontMetrics.descent - fontMetrics.ascent) * 1.15f
                val totalH = lines.size * lineH
                if (maxW <= availableWidthPx && totalH <= availableHeightPx) {
                    calculatedFontSize = testFs
                    foundFit = true
                    break
                }
                testFs -= 0.5f
            }
            if (!foundFit) {
                // Skala proporsional dari batas minimum
                measurePaint.textSize = dpToPx(8).toFloat()
                val maxW = lines.maxOfOrNull { line -> measurePaint.measureText(line) } ?: 1f
                val lineH = (measurePaint.fontMetrics.descent - measurePaint.fontMetrics.ascent) * 1.15f
                val totalH = lines.size * lineH
                val scaleW = if (maxW > availableWidthPx) availableWidthPx / maxW else 1f
                val scaleH = if (totalH > availableHeightPx) availableHeightPx / totalH else 1f
                val minScaleFactor = minOf(scaleW, scaleH)
                calculatedFontSize = (8f * minScaleFactor).coerceIn(3.5f, previewFontSize)
            }

            lines.forEach { lineText ->
                val lineTv = TextView(this).apply {
                    text = lineText
                    textSize = calculatedFontSize
                    typeface = layer.typeface
                    letterSpacing = layer.letterSpacing
                    gravity = Gravity.CENTER
                    maxLines = 1
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                }
                previewContainer.addView(lineTv)
            }

            card.addView(previewContainer)

            card.setOnClickListener {
                com.astral.typer.utils.UndoManager.saveState(canvasView.getLayers())

                layer.text = SpannableStringBuilder(variant.formattedText)
                layer.boxWidth = variant.boxWidth
                layer.textAlign = Layout.Alignment.ALIGN_CENTER

                activeEditText?.let { et ->
                    et.setText(variant.formattedText)
                }

                canvasView.invalidate()

                // Perbarui seleksi border card di tab Reshape tanpa reload seluruh menu
                populateReshapeCards(layout, layer)
            }

            layout.addView(card)
        }
    }

    // --- SPACING MENU ---
    private fun showSpacingMenu() {
        val container = prepareContainer()
        val layer = canvasView.getSelectedLayer() as? TextLayer ?: return

        container.addView(createInputView(layer, false))

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpToPx(16), dpToPx(8), dpToPx(16), dpToPx(8))
        }

        // Letter Spacing
        val letterSpacingRow = createControl("Letter Spacing", String.format("%.2f", layer.letterSpacing), "LETTER_SPACING",
            onMinus = {
                val et = activeEditText
                if (et != null && et.selectionStart != et.selectionEnd) {
                    val currentSpacing = (et.editableText.getSpans(et.selectionStart, et.selectionEnd, com.astral.typer.utils.LetterSpacingSpan::class.java).firstOrNull()?.spacing ?: layer.letterSpacing) - 0.01f
                    applySpanToSelection(com.astral.typer.utils.LetterSpacingSpan(currentSpacing))
                    binding.propertyDetailContainer.findViewWithTag<TextView>("LETTER_SPACING")?.text = String.format("%.2f", currentSpacing)
                } else {
                    layer.letterSpacing -= 0.01f
                    canvasView.invalidate()
                    binding.propertyDetailContainer.findViewWithTag<TextView>("LETTER_SPACING")?.text = String.format("%.2f", layer.letterSpacing)
                }
            },
            onPlus = {
                val et = activeEditText
                if (et != null && et.selectionStart != et.selectionEnd) {
                    val currentSpacing = (et.editableText.getSpans(et.selectionStart, et.selectionEnd, com.astral.typer.utils.LetterSpacingSpan::class.java).firstOrNull()?.spacing ?: layer.letterSpacing) + 0.01f
                    applySpanToSelection(com.astral.typer.utils.LetterSpacingSpan(currentSpacing))
                    binding.propertyDetailContainer.findViewWithTag<TextView>("LETTER_SPACING")?.text = String.format("%.2f", currentSpacing)
                } else {
                    layer.letterSpacing += 0.01f
                    canvasView.invalidate()
                    binding.propertyDetailContainer.findViewWithTag<TextView>("LETTER_SPACING")?.text = String.format("%.2f", layer.letterSpacing)
                }
            }
        )
        layout.addView(letterSpacingRow)

        // Line Spacing
        val lineSpacingRow = createControl("Line Spacing", "${layer.lineSpacing.toInt()}", "LINE_SPACING",
            onMinus = {
                layer.lineSpacing -= 5f
                canvasView.invalidate()
                binding.propertyDetailContainer.findViewWithTag<TextView>("LINE_SPACING")?.text = "${layer.lineSpacing.toInt()}"
            },
            onPlus = {
                layer.lineSpacing += 5f
                canvasView.invalidate()
                binding.propertyDetailContainer.findViewWithTag<TextView>("LINE_SPACING")?.text = "${layer.lineSpacing.toInt()}"
            }
        )
        layout.addView(lineSpacingRow)

        container.addView(layout)
    }

    private fun createFormattingTab(layer: TextLayer): View {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 8, 16, 8)
        }

        // Styles Row
        val stylesRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            weightSum = 4f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setPadding(0, 0, 0, 16)
        }

        val styleButtons = mutableListOf<TextView>()

        // Helper to update visual state of style buttons
        fun updateStyleButtons() {
            styleButtons.forEach { btn ->
                val type = btn.tag as String
                val isActive = when(type) {
                    "B" -> {
                        val et = activeEditText
                        if (et != null && et.text.isNotEmpty()) {
                            val spans = et.text.getSpans(0, et.text.length, StyleSpan::class.java)
                            spans.any { it.style == Typeface.BOLD || it.style == Typeface.BOLD_ITALIC }
                        } else layer.typeface.isBold || layer.isBold
                    }
                    "I" -> {
                        val et = activeEditText
                        if (et != null && et.text.isNotEmpty()) {
                            val spans = et.text.getSpans(0, et.text.length, StyleSpan::class.java)
                            spans.any { it.style == Typeface.ITALIC || it.style == Typeface.BOLD_ITALIC }
                        } else layer.typeface.isItalic || layer.isItalic
                    }
                    "U" -> {
                        val et = activeEditText
                        if (et != null && et.text.isNotEmpty()) {
                            val spans = et.text.getSpans(0, et.text.length, UnderlineSpan::class.java)
                            spans.isNotEmpty()
                        } else layer.isUnderline
                    }
                    "S" -> {
                        val et = activeEditText
                        if (et != null && et.text.isNotEmpty()) {
                            val spans = et.text.getSpans(0, et.text.length, StrikethroughSpan::class.java)
                            spans.isNotEmpty()
                        } else layer.isStrikethrough
                    }
                    else -> false
                }
                if (isActive) {
                    btn.background = GradientDrawable().apply {
                        setStroke(dpToPx(1), Color.WHITE)
                        cornerRadius = dpToPx(4).toFloat()
                    }
                } else {
                    btn.background = null
                }
            }
        }

        fun addStyleBtn(label: String, type: String, spanProvider: () -> Any) {
            val btn = TextView(this).apply {
                text = label
                textSize = 16f
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                gravity = Gravity.CENTER
                setPadding(0, 16, 0, 16)
                this.tag = type
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f
                )
                setOnClickListener {
                    applySpanToSelection(spanProvider())
                    updateStyleButtons()
                }
            }
            styleButtons.add(btn)
            stylesRow.addView(btn)
        }

        addStyleBtn("B", "B") { StyleSpan(Typeface.BOLD) }
        addStyleBtn("I", "I") { StyleSpan(Typeface.ITALIC) }
        addStyleBtn("U", "U") { UnderlineSpan() }
        addStyleBtn("S", "S") { StrikethroughSpan() }

        updateStyleButtons()
        layout.addView(stylesRow)

        // Alignment & Transform Row (Inline Alignment, Mirror H/V, and Shape Toggle)
        val alignRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val alignButtons = mutableListOf<View>()

        fun updateAlignButtons() {
            alignButtons.forEach { btn ->
                val type = btn.tag.toString()
                var isActive = false
                if (type == "JUSTIFY") {
                    isActive = layer.isJustified
                } else {
                    val align = when(type) {
                        "LEFT" -> Layout.Alignment.ALIGN_NORMAL
                        "CENTER" -> Layout.Alignment.ALIGN_CENTER
                        "RIGHT" -> Layout.Alignment.ALIGN_OPPOSITE
                        else -> Layout.Alignment.ALIGN_NORMAL
                    }
                    isActive = (layer.textAlign == align && !layer.isJustified)
                }

                if (isActive) {
                    btn.background = GradientDrawable().apply {
                        setStroke(dpToPx(1), Color.WHITE)
                        cornerRadius = dpToPx(4).toFloat()
                    }
                } else {
                    btn.background = null
                }
            }
        }

        fun addAlignBtn(iconRes: Int, tag: String, onClick: () -> Unit) {
            val btn = android.widget.ImageView(this).apply {
                setImageResource(iconRes)
                setColorFilter(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appIconTint))
                setPadding(0, 16, 0, 16)
                this.tag = tag
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f
                )
                setOnClickListener {
                    onClick()
                    updateAlignButtons()
                }
            }
            alignButtons.add(btn)
            alignRow.addView(btn)
        }

        addAlignBtn(R.drawable.ic_format_align_left, "LEFT") {
            layer.textAlign = Layout.Alignment.ALIGN_NORMAL
            layer.isJustified = false
            canvasView.invalidate()
        }
        addAlignBtn(R.drawable.ic_format_align_center, "CENTER") {
            layer.textAlign = Layout.Alignment.ALIGN_CENTER
            layer.isJustified = false
            canvasView.invalidate()
        }
        addAlignBtn(R.drawable.ic_format_align_right, "RIGHT") {
            layer.textAlign = Layout.Alignment.ALIGN_OPPOSITE
            layer.isJustified = false
            canvasView.invalidate()
        }
        addAlignBtn(R.drawable.ic_format_align_justify, "JUSTIFY") {
            layer.textAlign = Layout.Alignment.ALIGN_NORMAL
            layer.isJustified = true
            canvasView.invalidate()
        }
        updateAlignButtons()

        fun addActionBtn(iconRes: Int, onClick: () -> Unit) {
            val btn = android.widget.ImageView(this).apply {
                setImageResource(iconRes)
                setColorFilter(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appIconTint))
                setPadding(0, 16, 0, 16)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { onClick() }
            }
            alignRow.addView(btn)
        }

        addActionBtn(R.drawable.ic_mirror_horizontal) {
            layer.scaleX *= -1
            canvasView.invalidate()
        }
        addActionBtn(R.drawable.ic_mirror_vertical) {
            layer.scaleY *= -1
            canvasView.invalidate()
        }

        // Shape Toggle (Oval/Rect)
        val btnShape = android.widget.ImageView(this).apply {
            setImageResource(if (layer.isOval) R.drawable.ic_shape_oval else R.drawable.ic_crop_square)
            setColorFilter(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appIconTint))
            setPadding(0, 16, 0, 16)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                layer.isOval = !layer.isOval
                setImageResource(if (layer.isOval) R.drawable.ic_shape_oval else R.drawable.ic_crop_square)
                canvasView.invalidate()
            }
        }
        alignRow.addView(btnShape)

        layout.addView(alignRow)

        return layout
    }



    private fun shiftSelectionPosition(dx: Float, dy: Float, layer: TextLayer) {
        val et = activeEditText
        if (et != null && et.selectionStart != -1 && et.selectionEnd != -1 && et.selectionStart != et.selectionEnd) {
            val start = et.selectionStart
            val end = et.selectionEnd

            for (i in start until end) {
                // Get existing shift for this character
                val existingSpans = et.editableText.getSpans(i, i + 1, com.astral.typer.utils.PositionShiftSpan::class.java)
                var currentDx = 0f
                var currentDy = 0f

                if (existingSpans.isNotEmpty()) {
                    val span = existingSpans.first()
                    currentDx = span.shiftX
                    currentDy = span.shiftY
                    et.editableText.removeSpan(span)
                }

                val newDx = currentDx + dx
                val newDy = currentDy + dy

                if (newDx != 0f || newDy != 0f) {
                    et.editableText.setSpan(
                        com.astral.typer.utils.PositionShiftSpan(newDx, newDy),
                        i, i + 1, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                }
            }

            layer.text = buildLayerTextFromEditable(et.editableText)
            canvasView.invalidate()
        }
    }

    private fun createTransformTab(layer: TextLayer): View {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 8, 16, 8)
        }

        // Transform Checkboxes
        val transformTypes = listOf(
            "Bigger to Smaller",
            "Smaller to Bigger",
            "Zig-Zag",
            "Convex Upward",
            "Concave Downward",
            "Flag",
            "Flip Flag",
            "Centered Double/Triple Dots"
        )

        val checkBoxes = mutableMapOf<String, android.widget.CheckBox>()

        val slidersLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 8, 0, 8)
        }

        fun updateCheckboxesState() {
            val hasB2S = layer.transformTypes.contains("Bigger to Smaller")
            val hasS2B = layer.transformTypes.contains("Smaller to Bigger")
            val hasZigZag = layer.transformTypes.contains("Zig-Zag")
            val hasConvex = layer.transformTypes.contains("Convex Upward")
            val hasConcave = layer.transformTypes.contains("Concave Downward")
            val hasFlag = layer.transformTypes.contains("Flag")
            val hasFlipFlag = layer.transformTypes.contains("Flip Flag")
            val hasDots = layer.transformTypes.contains("Centered Double/Triple Dots")

            // Bigger to Smaller
            val b2sDisabled = hasS2B
            checkBoxes["Bigger to Smaller"]?.isEnabled = !b2sDisabled
            checkBoxes["Bigger to Smaller"]?.alpha = if (b2sDisabled) 0.5f else 1.0f

            // Smaller to Bigger
            val s2bDisabled = hasB2S
            checkBoxes["Smaller to Bigger"]?.isEnabled = !s2bDisabled
            checkBoxes["Smaller to Bigger"]?.alpha = if (s2bDisabled) 0.5f else 1.0f

            // Zig-Zag
            val zigZagDisabled = hasFlag || hasFlipFlag
            checkBoxes["Zig-Zag"]?.isEnabled = !zigZagDisabled
            checkBoxes["Zig-Zag"]?.alpha = if (zigZagDisabled) 0.5f else 1.0f

            // Convex Upward
            val convexDisabled = hasConcave || hasZigZag || hasFlag || hasFlipFlag
            checkBoxes["Convex Upward"]?.isEnabled = !convexDisabled
            checkBoxes["Convex Upward"]?.alpha = if (convexDisabled) 0.5f else 1.0f

            // Concave Downward
            val concaveDisabled = hasConvex || hasZigZag || hasFlag || hasFlipFlag
            checkBoxes["Concave Downward"]?.isEnabled = !concaveDisabled
            checkBoxes["Concave Downward"]?.alpha = if (concaveDisabled) 0.5f else 1.0f

            // Flag / Flip Flag (mutually exclusive: the active one greys out the other)
            val flagConflict = hasZigZag
            val flagDisabled = flagConflict || hasFlipFlag
            val flipFlagDisabled = flagConflict || hasFlag
            checkBoxes["Flag"]?.isEnabled = !flagDisabled
            checkBoxes["Flag"]?.alpha = if (flagDisabled) 0.5f else 1.0f
            checkBoxes["Flip Flag"]?.isEnabled = !flipFlagDisabled
            checkBoxes["Flip Flag"]?.alpha = if (flipFlagDisabled) 0.5f else 1.0f

            // Sliders UI
            slidersLayout.removeAllViews()

            if (hasB2S || hasS2B) {
                val s1 = createSlider("Zoom Multiplier: ${(layer.transformSizeMultiplier * 100).toInt()}%", (layer.transformSizeMultiplier * 100).toInt(), 300) { v ->
                    layer.transformSizeMultiplier = v / 100f
                    canvasView.invalidate()
                }
                val tv1 = s1.findViewWithTag<TextView>("SLIDER_LABEL")
                s1.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        layer.transformSizeMultiplier = p / 100f
                        tv1?.text = "Zoom Multiplier: $p%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                slidersLayout.addView(s1)
            }

            if (hasConvex || hasConcave) {
                val s2 = createSlider("Curve Angle: ${(layer.transformAngleMultiplier * 100).toInt()}%", (layer.transformAngleMultiplier * 100).toInt(), 300) { v ->
                    layer.transformAngleMultiplier = v / 100f
                    canvasView.invalidate()
                }
                val tv2 = s2.findViewWithTag<TextView>("SLIDER_LABEL")
                s2.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        layer.transformAngleMultiplier = p / 100f
                        tv2?.text = "Curve Angle: $p%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                slidersLayout.addView(s2)
            }

            if (hasDots) {
                val s4 = createSlider("Dots Height: ${(layer.transformDotsMultiplier * 100).toInt()}%", (layer.transformDotsMultiplier * 100).toInt(), 200) { v ->
                    layer.transformDotsMultiplier = v / 100f
                    canvasView.invalidate()
                }
                val tv4 = s4.findViewWithTag<TextView>("SLIDER_LABEL")
                s4.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        layer.transformDotsMultiplier = p / 100f
                        tv4?.text = "Dots Height: $p%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                slidersLayout.addView(s4)
            }

            if (hasFlag || hasFlipFlag) {
                val flagPct = (layer.flagIntensity * 100).toInt()
                val s5 = createSlider("Flag Intensity: $flagPct%", flagPct, 300) { v ->
                    layer.flagIntensity = v / 100f
                    canvasView.invalidate()
                }
                val tv5 = s5.findViewWithTag<TextView>("SLIDER_LABEL")
                s5.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                        layer.flagIntensity = p / 100f
                        tv5?.text = "Flag Intensity: $p%"
                        canvasView.invalidate()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                slidersLayout.addView(s5)
            }


        }

        for (type in transformTypes) {
            val cb = android.widget.CheckBox(this).apply {
                text = type
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                buttonTintList = android.content.res.ColorStateList.valueOf(Color.CYAN)
                isChecked = layer.transformTypes.contains(type)

                setOnCheckedChangeListener { _, isChecked ->
                    if (isChecked) {
                        layer.transformTypes.add(type)
                    } else {
                        layer.transformTypes.remove(type)
                    }

                    // Mutual exclusion logic (uncheck incompatible active items)
                    if (isChecked) {
                        when (type) {
                            "Bigger to Smaller" -> {
                                layer.transformTypes.remove("Smaller to Bigger")
                                checkBoxes["Smaller to Bigger"]?.isChecked = false
                            }
                            "Smaller to Bigger" -> {
                                layer.transformTypes.remove("Bigger to Smaller")
                                checkBoxes["Bigger to Smaller"]?.isChecked = false
                            }
                            "Zig-Zag" -> {
                                layer.transformTypes.remove("Convex Upward")
                                checkBoxes["Convex Upward"]?.isChecked = false
                                layer.transformTypes.remove("Concave Downward")
                                checkBoxes["Concave Downward"]?.isChecked = false
                                layer.transformTypes.remove("Flag")
                                checkBoxes["Flag"]?.isChecked = false
                                layer.transformTypes.remove("Flip Flag")
                                checkBoxes["Flip Flag"]?.isChecked = false
                            }
                            "Convex Upward" -> {
                                layer.transformTypes.remove("Concave Downward")
                                checkBoxes["Concave Downward"]?.isChecked = false
                                layer.transformTypes.remove("Zig-Zag")
                                checkBoxes["Zig-Zag"]?.isChecked = false
                                layer.transformTypes.remove("Flag")
                                checkBoxes["Flag"]?.isChecked = false
                                layer.transformTypes.remove("Flip Flag")
                                checkBoxes["Flip Flag"]?.isChecked = false
                            }
                            "Concave Downward" -> {
                                layer.transformTypes.remove("Convex Upward")
                                checkBoxes["Convex Upward"]?.isChecked = false
                                layer.transformTypes.remove("Zig-Zag")
                                checkBoxes["Zig-Zag"]?.isChecked = false
                                layer.transformTypes.remove("Flag")
                                checkBoxes["Flag"]?.isChecked = false
                                layer.transformTypes.remove("Flip Flag")
                                checkBoxes["Flip Flag"]?.isChecked = false
                            }
                            "Flag" -> {
                                layer.transformTypes.remove("Zig-Zag")
                                checkBoxes["Zig-Zag"]?.isChecked = false
                                layer.transformTypes.remove("Convex Upward")
                                checkBoxes["Convex Upward"]?.isChecked = false
                                layer.transformTypes.remove("Concave Downward")
                                checkBoxes["Concave Downward"]?.isChecked = false
                                layer.transformTypes.remove("Flip Flag")
                                checkBoxes["Flip Flag"]?.isChecked = false
                            }
                            "Flip Flag" -> {
                                layer.transformTypes.remove("Zig-Zag")
                                checkBoxes["Zig-Zag"]?.isChecked = false
                                layer.transformTypes.remove("Convex Upward")
                                checkBoxes["Convex Upward"]?.isChecked = false
                                layer.transformTypes.remove("Concave Downward")
                                checkBoxes["Concave Downward"]?.isChecked = false
                                layer.transformTypes.remove("Flag")
                                checkBoxes["Flag"]?.isChecked = false
                            }

                        }
                    }

                    updateCheckboxesState()

                    canvasView.invalidate()
                }
            }
            checkBoxes[type] = cb
            layout.addView(cb)
        }




        updateCheckboxesState()
        layout.addView(slidersLayout)

        // Add D-pad for shifting letters
        val dpadLabel = TextView(this).apply {
            text = "Shift Selected Text Position"
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary))
            textSize = 14f
            setPadding(0, 16, 0, 8)
        }
        layout.addView(dpadLabel)

        val dpadLayout = GridLayout(this).apply {
            columnCount = 3
            rowCount = 3
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.CENTER_HORIZONTAL }
        }

        fun createArrowBtn(iconName: String, onClick: () -> Unit): View {
            return TextView(this).apply {
                text = iconName
                textSize = 24f
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                gravity = Gravity.CENTER
                setPadding(16, 16, 16, 16)
                background = GradientDrawable().apply {
                    setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                    setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                    cornerRadius = 8f
                }
                setOnClickListener { onClick() }
            }
        }

        val btnUp = createArrowBtn("▲") { shiftSelectionPosition(0f, -5f, layer) }
        val btnDown = createArrowBtn("▼") { shiftSelectionPosition(0f, 5f, layer) }
        val btnLeft = createArrowBtn("◀") { shiftSelectionPosition(-5f, 0f, layer) }
        val btnRight = createArrowBtn("▶") { shiftSelectionPosition(5f, 0f, layer) }
        val empty1 = View(this)
        val empty2 = View(this)
        val empty3 = View(this)
        val empty4 = View(this)

        // Row 0
        dpadLayout.addView(empty1, GridLayout.LayoutParams(GridLayout.spec(0), GridLayout.spec(0)).apply { width = dpToPx(50); height = dpToPx(50) })
        dpadLayout.addView(btnUp, GridLayout.LayoutParams(GridLayout.spec(0), GridLayout.spec(1)).apply { width = dpToPx(50); height = dpToPx(50) })
        dpadLayout.addView(empty2, GridLayout.LayoutParams(GridLayout.spec(0), GridLayout.spec(2)).apply { width = dpToPx(50); height = dpToPx(50) })
        // Row 1
        dpadLayout.addView(btnLeft, GridLayout.LayoutParams(GridLayout.spec(1), GridLayout.spec(0)).apply { width = dpToPx(50); height = dpToPx(50) })
        dpadLayout.addView(empty3, GridLayout.LayoutParams(GridLayout.spec(1), GridLayout.spec(1)).apply { width = dpToPx(50); height = dpToPx(50) })
        dpadLayout.addView(btnRight, GridLayout.LayoutParams(GridLayout.spec(1), GridLayout.spec(2)).apply { width = dpToPx(50); height = dpToPx(50) })
        // Row 2
        dpadLayout.addView(empty4, GridLayout.LayoutParams(GridLayout.spec(2), GridLayout.spec(0)).apply { width = dpToPx(50); height = dpToPx(50) })
        dpadLayout.addView(btnDown, GridLayout.LayoutParams(GridLayout.spec(2), GridLayout.spec(1)).apply { width = dpToPx(50); height = dpToPx(50) })

        layout.addView(dpadLayout)

        return layout
    }

    private fun createControl(label: String, valueStr: String, tag: String, onMinus: () -> Unit, onPlus: () -> Unit, compact: Boolean = false): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, if (compact) 4 else 8, 0, if (compact) 4 else 8)
        }

        val tvLabel = TextView(this).apply {
            text = label
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary))
            textSize = if (compact) 12f else 14f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val btnWidth = if (compact) dpToPx(30) else dpToPx(40)
        val btnHeight = if (compact) dpToPx(28) else dpToPx(30)
        val valueWidth = if (compact) dpToPx(55) else dpToPx(80)

        val btnMinus = TextView(this).apply {
            this.tag = "MINUS_BTN"
            text = "-"
            textSize = 18f
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                cornerRadius = dpToPx(4).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(btnWidth, btnHeight)
            setOnClickListener { onMinus() }
        }

        val tvValue = TextView(this).apply {
            text = valueStr
            this.tag = tag // Set Tag for Sync
            setTextColor(Color.CYAN)
            textSize = if (compact) 12f else 14f
            maxLines = 1
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(valueWidth, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        val btnPlus = TextView(this).apply {
            this.tag = "PLUS_BTN"
            text = "+"
            textSize = 18f
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                cornerRadius = dpToPx(4).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(btnWidth, btnHeight)
            setOnClickListener { onPlus() }
        }

        row.addView(tvLabel)
        row.addView(btnMinus)
        row.addView(tvValue)
        row.addView(btnPlus)
        return row
    }

    private fun createSizeTab(layer: TextLayer): View {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12, 6, 12, 6)
        }

        // Text Size
        val textSizeControl = createControl("Text Size", "${layer.fontSize.toInt()} pt", "VAL_TEXT_SIZE",
            onMinus = {
                val et = activeEditText
                if (et != null && et.selectionStart != et.selectionEnd) {
                    val newSize = (getSelectedSpanSize(et, layer) - 1).coerceAtLeast(10)
                    applySpanToSelection(android.text.style.AbsoluteSizeSpan(newSize))
                    ((canvasView.parent as? View)?.findViewWithTag<TextView>("VAL_TEXT_SIZE"))?.text = "$newSize pt"
                } else {
                    layer.fontSize = (layer.fontSize - 1).coerceAtLeast(10f)
                    canvasView.invalidate()
                    ((canvasView.parent as? View)?.findViewWithTag<TextView>("VAL_TEXT_SIZE"))?.text = "${layer.fontSize.toInt()} pt"
                }
            },
            onPlus = {
                val et = activeEditText
                if (et != null && et.selectionStart != et.selectionEnd) {
                    val newSize = getSelectedSpanSize(et, layer) + 1
                    applySpanToSelection(android.text.style.AbsoluteSizeSpan(newSize))
                    ((canvasView.parent as? View)?.findViewWithTag<TextView>("VAL_TEXT_SIZE"))?.text = "$newSize pt"
                } else {
                    layer.fontSize += 1
                    canvasView.invalidate()
                    ((canvasView.parent as? View)?.findViewWithTag<TextView>("VAL_TEXT_SIZE"))?.text = "${layer.fontSize.toInt()} pt"
                }
            },
            compact = true
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(0, 4, dpToPx(6), 4)
        }
        val tvSizeVal = textSizeControl.findViewWithTag<TextView>("VAL_TEXT_SIZE")
        textSizeControl.findViewWithTag<View>("MINUS_BTN")?.setOnClickListener {
            val et = activeEditText
            if (et != null && et.selectionStart != et.selectionEnd) {
                val newSize = (getSelectedSpanSize(et, layer) - 1).coerceAtLeast(10)
                applySpanToSelection(android.text.style.AbsoluteSizeSpan(newSize))
                tvSizeVal?.text = "$newSize pt"
            } else {
                layer.fontSize = (layer.fontSize - 1).coerceAtLeast(10f)
                canvasView.invalidate()
                tvSizeVal?.text = "${layer.fontSize.toInt()} pt"
            }
        }
        textSizeControl.findViewWithTag<View>("PLUS_BTN")?.setOnClickListener {
            val et = activeEditText
            if (et != null && et.selectionStart != et.selectionEnd) {
                val newSize = getSelectedSpanSize(et, layer) + 1
                applySpanToSelection(android.text.style.AbsoluteSizeSpan(newSize))
                tvSizeVal?.text = "$newSize pt"
            } else {
                layer.fontSize += 1
                canvasView.invalidate()
                tvSizeVal?.text = "${layer.fontSize.toInt()} pt"
            }
        }

        // Box Scale
        val scaleControl = createControl("Box Scale", "${(layer.scale * 100).toInt()}%", "VAL_BOX_SCALE",
            onMinus = {
                val s = (layer.scale - 0.01f).coerceAtLeast(0.01f)
                layer.scaleX = s
                layer.scaleY = s
                canvasView.invalidate()
                ((canvasView.parent as? View)?.findViewWithTag<TextView>("VAL_BOX_SCALE"))?.text = "${(layer.scale * 100).toInt()}%"
            },
            onPlus = {
                val s = layer.scale + 0.01f
                layer.scaleX = s
                layer.scaleY = s
                canvasView.invalidate()
                ((canvasView.parent as? View)?.findViewWithTag<TextView>("VAL_BOX_SCALE"))?.text = "${(layer.scale * 100).toInt()}%"
            },
            compact = true
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dpToPx(6), 4, 0, 4)
        }
        val tvScaleVal = scaleControl.findViewWithTag<TextView>("VAL_BOX_SCALE")
        scaleControl.findViewWithTag<View>("MINUS_BTN")?.setOnClickListener {
            val s = (layer.scale - 0.01f).coerceAtLeast(0.01f)
            layer.scaleX = s
            layer.scaleY = s
            canvasView.invalidate()
            tvScaleVal?.text = "${(layer.scale * 100).toInt()}%"
        }
        scaleControl.findViewWithTag<View>("PLUS_BTN")?.setOnClickListener {
            val s = layer.scale + 0.01f
            layer.scaleX = s
            layer.scaleY = s
            canvasView.invalidate()
            tvScaleVal?.text = "${(layer.scale * 100).toInt()}%"
        }

        // Row 1: Text Size & Box Scale (2 Columns)
        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            addView(textSizeControl)
            addView(scaleControl)
        }
        layout.addView(row1)

        // Box Width
        val widthVal = layer.boxWidth ?: 0f
        val widthStr = if (widthVal <= 0) "Auto" else "${widthVal.toInt()} pt"
        fun notifyReshapeIfVisible() {
            // User mengubah box width secara manual -> hapus cache variasi reshape
            layer.cachedReshapeVariants = null
            val reshapeLayout = binding.propertyDetailContainer.findViewWithTag<LinearLayout>("RESHAPE_CARDS_LAYOUT")
            if (reshapeLayout != null && reshapeLayout.isShown) {
                populateReshapeCards(reshapeLayout, layer)
            }
        }
        val widthControl = createControl("Box Width", widthStr, "VAL_BOX_WIDTH",
            onMinus = {
                val w = (layer.boxWidth ?: layer.getWidth()) - 1f
                layer.boxWidth = w.coerceAtLeast(50f)
                canvasView.invalidate()
                ((canvasView.parent as? View)?.findViewWithTag<TextView>("VAL_BOX_WIDTH"))?.text = "${layer.boxWidth!!.toInt()} pt"
                notifyReshapeIfVisible()
            },
            onPlus = {
                 val w = (layer.boxWidth ?: layer.getWidth()) + 1f
                layer.boxWidth = w
                canvasView.invalidate()
                ((canvasView.parent as? View)?.findViewWithTag<TextView>("VAL_BOX_WIDTH"))?.text = "${layer.boxWidth!!.toInt()} pt"
                notifyReshapeIfVisible()
            },
            compact = true
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(0, 4, dpToPx(6), 4)
        }
        val tvWidthVal = widthControl.findViewWithTag<TextView>("VAL_BOX_WIDTH")
        widthControl.findViewWithTag<View>("MINUS_BTN")?.setOnClickListener {
            val w = (layer.boxWidth ?: layer.getWidth()) - 1f
            layer.boxWidth = w.coerceAtLeast(50f)
            canvasView.invalidate()
            tvWidthVal?.text = "${layer.boxWidth!!.toInt()} pt"
            notifyReshapeIfVisible()
        }
        widthControl.findViewWithTag<View>("PLUS_BTN")?.setOnClickListener {
            val w = (layer.boxWidth ?: layer.getWidth()) + 1f
            layer.boxWidth = w
            canvasView.invalidate()
            tvWidthVal?.text = "${layer.boxWidth!!.toInt()} pt"
            notifyReshapeIfVisible()
        }

        // Rotate
        val rotateControl = createControl("Rotate", "${layer.rotation.toInt()}°", "VAL_ROTATE",
            onMinus = {
                layer.rotation -= 1f
                canvasView.invalidate()
                ((canvasView.parent as? View)?.findViewWithTag<TextView>("VAL_ROTATE"))?.text = "${layer.rotation.toInt()}°"
            },
            onPlus = {
                layer.rotation += 1f
                canvasView.invalidate()
                ((canvasView.parent as? View)?.findViewWithTag<TextView>("VAL_ROTATE"))?.text = "${layer.rotation.toInt()}°"
            },
            compact = true
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dpToPx(6), 4, 0, 4)
        }
        val tvRotateVal = rotateControl.findViewWithTag<TextView>("VAL_ROTATE")
        rotateControl.findViewWithTag<View>("MINUS_BTN")?.setOnClickListener {
            layer.rotation -= 1f
            canvasView.invalidate()
            tvRotateVal?.text = "${layer.rotation.toInt()}°"
        }
        rotateControl.findViewWithTag<View>("PLUS_BTN")?.setOnClickListener {
            layer.rotation += 1f
            canvasView.invalidate()
            tvRotateVal?.text = "${layer.rotation.toInt()}°"
        }

        // Row 2: Box Width & Rotate (2 Columns)
        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            addView(widthControl)
            addView(rotateControl)
        }
        layout.addView(row2)

        // Row 3: Weight Slider (manipulates font thickness & thinness regardless of font support)
        fun formatWeightLabel(w: Int): String {
            val sign = if (w > 0) "+" else ""
            return "Weight: $sign$w"
        }

        val weightWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setPadding(0, dpToPx(4), 0, dpToPx(2))
        }

        val initialWeightInt = layer.textWeight.toInt().coerceIn(-100, 100)
        val tvWeightLabel = TextView(this).apply {
            text = formatWeightLabel(initialWeightInt)
            textSize = 12f
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            tag = "VAL_TEXT_WEIGHT"
        }

        val weightRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val sbWeight = SeekBar(this).apply {
            max = 200 // 0..200 -> -100..+100 (center = 100 -> 0)
            progress = initialWeightInt + 100
            tag = "SLIDER_TEXT_WEIGHT"
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    val weightVal = (p - 100).coerceIn(-100, 100)
                    layer.textWeight = weightVal.toFloat()
                    tvWeightLabel.text = formatWeightLabel(weightVal)
                    canvasView.invalidate()
                }
                override fun onStartTrackingTouch(s: SeekBar?) {
                    canvasView.isSliderInteracting = true
                }
                override fun onStopTrackingTouch(s: SeekBar?) {
                    canvasView.isSliderInteracting = false
                    canvasView.invalidate()
                }
            })
        }

        tvWeightLabel.setOnClickListener {
            sbWeight.progress = 100
        }

        val btnWeightMinus = TextView(this).apply {
            text = "−"
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            background = androidx.core.content.ContextCompat.getDrawable(this@EditorActivity, R.drawable.bg_button_dynamic)
            val btnSize = dpToPx(28)
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize)
            setOnClickListener {
                if (sbWeight.progress > 0) {
                    sbWeight.progress -= 1
                }
            }
        }

        val btnWeightPlus = TextView(this).apply {
            text = "+"
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            background = androidx.core.content.ContextCompat.getDrawable(this@EditorActivity, R.drawable.bg_button_dynamic)
            val btnSize = dpToPx(28)
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize)
            setOnClickListener {
                if (sbWeight.progress < sbWeight.max) {
                    sbWeight.progress += 1
                }
            }
        }

        weightRow.addView(btnWeightMinus)
        weightRow.addView(sbWeight)
        weightRow.addView(btnWeightPlus)
        weightWrap.addView(tvWeightLabel)
        weightWrap.addView(weightRow)
        layout.addView(weightWrap)

        return layout
    }

    private fun createSlider(label: String, initial: Int, max: Int, onChange: (Int) -> Unit): View {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0,8,0,8) }
        val tv = TextView(this).apply {
            text = label
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            tag = "SLIDER_LABEL"
        }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }

        val btnMinus = TextView(this).apply {
            text = "−"
            textSize = 16f
            gravity = android.view.Gravity.CENTER
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            background = androidx.core.content.ContextCompat.getDrawable(this@EditorActivity, R.drawable.bg_button_dynamic)
            val btnSize = dpToPx(32)
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize)
            tag = "SLIDER_MINUS"
        }

        val sb = SeekBar(this).apply {
            this.max = max
            progress = initial
            tag = "SLIDER_BAR"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) { onChange(p) }
                override fun onStartTrackingTouch(s: SeekBar?) {
                    canvasView.isSliderInteracting = true
                }
                override fun onStopTrackingTouch(s: SeekBar?) {
                    canvasView.isSliderInteracting = false
                    canvasView.invalidate()
                }
            })
        }

        val btnPlus = TextView(this).apply {
            text = "+"
            textSize = 16f
            gravity = android.view.Gravity.CENTER
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            background = androidx.core.content.ContextCompat.getDrawable(this@EditorActivity, R.drawable.bg_button_dynamic)
            val btnSize = dpToPx(32)
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize)
            tag = "SLIDER_PLUS"
        }

        btnMinus.setOnClickListener {
            if (sb.progress > 0) {
                sb.progress -= 1
            }
        }

        btnPlus.setOnClickListener {
            if (sb.progress < sb.max) {
                sb.progress += 1
            }
        }

        row.addView(btnMinus)
        row.addView(sb)
        row.addView(btnPlus)

        wrap.addView(tv)
        wrap.addView(row)
        return wrap
    }

    private fun createColorList(
        currentColor: Int,
        onColorPicked: (Int) -> Unit,
        onPaletteClick: () -> Unit
    ): View {
        // Use ColorPickerHelper.createPaletteView logic
        return ColorPickerHelper.createPaletteView(
            this,
            { color ->
                if (currentColor == color) {
                     onColorPicked(color)
                } else {
                     onColorPicked(color)
                }
            },
            { onPaletteClick(); 0 },
            currentColor
        )
    }

    // Adjusted Color List creation to match new Helper
    private fun createColorScroll(
        currentColor: Int,
        onColorPicked: (Int) -> Unit,
        onPaletteClick: () -> Unit
    ): View {
        val scroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(16, 8, 16, 8)
        }

        // Eyedropper Button
        val btnEyedropper = android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ic_menu_eyedropper)
            setColorFilter(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appIconTint))
            setPadding(24, 16, 24, 16)
            background = GradientDrawable().apply { setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor)); setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor)); cornerRadius = dpToPx(8).toFloat() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(0, 0, 16, 0)
            }
            setOnClickListener {
                canvasView.setEyedropperMode(true)
                canvasView.onColorPickedListener = { color ->
                    onColorPicked(color)
                    Toast.makeText(context, "Color Picked", Toast.LENGTH_SHORT).show()
                }
                Toast.makeText(context, "Tap canvas to pick", Toast.LENGTH_SHORT).show()
            }
        }
        list.addView(btnEyedropper)

        // Palette Button
        val btnPalette = android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ic_menu_palette)
            setColorFilter(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appIconTint))
            setPadding(24, 16, 24, 16)
            background = GradientDrawable().apply { setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor)); setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor)); cornerRadius = dpToPx(8).toFloat() }
            setOnClickListener { onPaletteClick() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(0, 0, 16, 0)
            }
        }
        list.addView(btnPalette)

        // Use Helper for the rest
        val palette = ColorPickerHelper.createPaletteView(this@EditorActivity, onColorPicked, null, currentColor)
        list.addView(palette)

        scroll.addView(list)
        return scroll
    }

    private fun showShadowControls() {
        val container = prepareContainer()
        val layer = canvasView.getSelectedLayer() ?: return
        val stylableLayer = layer as? StylableLayer ?: return

        // Tabs
        val tabsLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = 2f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 8, 0, 8) }
        }

        val contentContainer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // Tab Views
        // 1. Drop Shadow
        val dropShadowView = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            val layout = LinearLayout(this@EditorActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(16, 8, 16, 8)
            }
            val currentShadowRadius = stylableLayer.shadowRadius
            val currentShadowDx = stylableLayer.shadowDx
            val currentShadowDy = stylableLayer.shadowDy

            // Color
            layout.addView(createColorScroll(stylableLayer.shadowColor,
                { c ->
                    if (stylableLayer.shadowColor == c && (stylableLayer.shadowRadius > 0 || stylableLayer.shadowThickness > 0)) {
                        stylableLayer.shadowRadius = 0f
                        stylableLayer.shadowThickness = 0f
                    } else {
                        stylableLayer.shadowColor = c
                        if (stylableLayer.shadowRadius == 0f && stylableLayer.shadowThickness == 0f) stylableLayer.shadowRadius = 10f
                    }
                    canvasView.invalidate()
                    showShadowControls()
                },
                {
                    showColorWheelDialogForProperty(stylableLayer.shadowColor) { c ->
                        stylableLayer.shadowColor = c
                        if (stylableLayer.shadowRadius == 0f && stylableLayer.shadowThickness == 0f) stylableLayer.shadowRadius = 10f
                        canvasView.invalidate()
                        showShadowControls()
                    }
                }
            ))

            val blurRadiusSlider = createSlider("Blur Radius", currentShadowRadius.toInt(), 50) {
                stylableLayer.shadowRadius = it.toFloat()
                canvasView.invalidate()
            }
            blurRadiusSlider.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    stylableLayer.shadowRadius = progress.toFloat()
                    canvasView.invalidate()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
            layout.addView(blurRadiusSlider)
            layout.addView(createSlider("DX", (currentShadowDx + 50).toInt(), 100) {
                stylableLayer.shadowDx = (it - 50).toFloat()
                canvasView.invalidate()
            })
            layout.addView(createSlider("DY", (currentShadowDy + 50).toInt(), 100) {
                stylableLayer.shadowDy = (it - 50).toFloat()
                canvasView.invalidate()
            })
            val thickSlider = createSlider("Thickness: ${stylableLayer.shadowThickness.toInt()}", stylableLayer.shadowThickness.toInt(), 300) { p ->
                stylableLayer.shadowThickness = p.toFloat()
                canvasView.invalidate()
            }
            val tvThickLabel = thickSlider.findViewWithTag<TextView>("SLIDER_LABEL")
            thickSlider.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    stylableLayer.shadowThickness = progress.toFloat()
                    tvThickLabel?.text = "Thickness: $progress"
                    canvasView.invalidate()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
            layout.addView(thickSlider)
            val btnCenter = android.widget.Button(this@EditorActivity).apply {
                text = "Center"
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                background = GradientDrawable().apply {
                    setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                    setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                    cornerRadius = dpToPx(8).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(0, 16, 0, 16)
                }
                setOnClickListener {
                    stylableLayer.shadowDx = 0f
                    stylableLayer.shadowDy = 0f
                    canvasView.invalidate()
                    showShadowControls()
                }
            }
            layout.addView(btnCenter)

            val cbDropIncludeStroke = android.widget.CheckBox(this@EditorActivity).apply {
                text = "Include stroke"
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                isChecked = stylableLayer.isDropShadowIncludeStroke
                buttonTintList = android.content.res.ColorStateList.valueOf(Color.CYAN)
                setOnCheckedChangeListener { _, isChecked ->
                    stylableLayer.isDropShadowIncludeStroke = isChecked
                    canvasView.invalidate()
                }
            }
            layout.addView(cbDropIncludeStroke)

            addView(layout)
        }

        // 2. Motion Shadow
        val motionShadowView = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            val layout = LinearLayout(this@EditorActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(16, 8, 16, 8)
            }
            val currentMShadowDist = stylableLayer.motionShadowDistance
            val currentMShadowAngle = stylableLayer.motionShadowAngle
            val currentMShadowStroke = stylableLayer.isMotionShadowIncludeStroke

            // Color
            layout.addView(createColorScroll(stylableLayer.shadowColor,
                { c ->
                    if (stylableLayer.shadowColor == c && (stylableLayer.motionShadowDistance > 0 || stylableLayer.motionShadowThickness > 0)) {
                        stylableLayer.motionShadowDistance = 0f
                        stylableLayer.motionShadowThickness = 0f
                    } else {
                        stylableLayer.shadowColor = c
                        if (stylableLayer.motionShadowDistance == 0f && stylableLayer.motionShadowThickness == 0f) stylableLayer.motionShadowDistance = 20f
                    }
                    canvasView.invalidate()
                    showShadowControls()
                },
                {
                    showColorWheelDialogForProperty(stylableLayer.shadowColor) { c ->
                        stylableLayer.shadowColor = c
                        if (stylableLayer.motionShadowDistance == 0f && stylableLayer.motionShadowThickness == 0f) stylableLayer.motionShadowDistance = 20f
                        canvasView.invalidate()
                        showShadowControls()
                    }
                }
            ))

            // Angle
            var angleSlider: View? = null
            angleSlider = createSlider("Blur Angle: ${currentMShadowAngle}°", currentMShadowAngle, 360) { p ->
                stylableLayer.motionShadowAngle = p
                angleSlider?.findViewWithTag<TextView>("SLIDER_LABEL")?.text = "Blur Angle: $p°"
                canvasView.invalidate()
            }
            val tvAngleLabel = angleSlider.findViewWithTag<TextView>("SLIDER_LABEL")
            angleSlider.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    stylableLayer.motionShadowAngle = progress
                    tvAngleLabel?.text = "Blur Angle: $progress°"
                    canvasView.invalidate()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
            layout.addView(angleSlider)

            // Distance
            var distSlider: View? = null
            distSlider = createSlider("Blur Distance: ${currentMShadowDist.toInt()}", currentMShadowDist.toInt(), 200) { p ->
                stylableLayer.motionShadowDistance = p.toFloat()
                distSlider?.findViewWithTag<TextView>("SLIDER_LABEL")?.text = "Blur Distance: $p"
                canvasView.invalidate()
            }
            val tvDistLabel = distSlider.findViewWithTag<TextView>("SLIDER_LABEL")
            distSlider.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    stylableLayer.motionShadowDistance = progress.toFloat()
                    tvDistLabel?.text = "Blur Distance: $progress"
                    canvasView.invalidate()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
            layout.addView(distSlider)

            // DX
            layout.addView(createSlider("DX", (stylableLayer.motionShadowDx + 50).toInt(), 100) {
                stylableLayer.motionShadowDx = (it - 50).toFloat()
                canvasView.invalidate()
            })

            // DY
            layout.addView(createSlider("DY", (stylableLayer.motionShadowDy + 50).toInt(), 100) {
                stylableLayer.motionShadowDy = (it - 50).toFloat()
                canvasView.invalidate()
            })

            // Center Button for Motion Shadow
            val btnMotionCenter = android.widget.Button(this@EditorActivity).apply {
                text = "Center"
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                background = GradientDrawable().apply {
                    setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                    setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                    cornerRadius = dpToPx(8).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(0, 8, 0, 8)
                }
                setOnClickListener {
                    stylableLayer.motionShadowDx = 0f
                    stylableLayer.motionShadowDy = 0f
                    canvasView.invalidate()
                    showShadowControls()
                }
            }
            layout.addView(btnMotionCenter)

            // Thickness
            val thickSlider = createSlider("Thickness: ${stylableLayer.motionShadowThickness.toInt()}", stylableLayer.motionShadowThickness.toInt(), 20) { p ->
                stylableLayer.motionShadowThickness = p.toFloat()
                canvasView.invalidate()
            }
            val tvThickLabel = thickSlider.findViewWithTag<TextView>("SLIDER_LABEL")
            thickSlider.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    stylableLayer.motionShadowThickness = progress.toFloat()
                    tvThickLabel?.text = "Thickness: $progress"
                    canvasView.invalidate()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
            layout.addView(thickSlider)

            // Kernel Size (Iterations)
            var kernelSlider: View? = null
            val currentKernel = stylableLayer.motionShadowKernelSize.coerceIn(1, 100)
            kernelSlider = createSlider("Kernel Size: $currentKernel", currentKernel, 100) { p ->
                val valClamped = kotlin.math.max(1, p)
                stylableLayer.motionShadowKernelSize = valClamped
                kernelSlider?.findViewWithTag<TextView>("SLIDER_LABEL")?.text = "Kernel Size: $valClamped"
                canvasView.invalidate()
            }
            val tvKernelLabel = kernelSlider.findViewWithTag<TextView>("SLIDER_LABEL")
            kernelSlider.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val valClamped = kotlin.math.max(1, progress)
                    stylableLayer.motionShadowKernelSize = valClamped
                    tvKernelLabel?.text = "Kernel Size: $valClamped"
                    canvasView.invalidate()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
            layout.addView(kernelSlider)

            // Include Stroke Checkbox
            val cbIncludeStroke = android.widget.CheckBox(this@EditorActivity).apply {
                text = "Include stroke"
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                isChecked = currentMShadowStroke
                buttonTintList = android.content.res.ColorStateList.valueOf(Color.CYAN)
                setOnCheckedChangeListener { _, isChecked ->
                    stylableLayer.isMotionShadowIncludeStroke = isChecked
                    canvasView.invalidate()
                }
            }
            layout.addView(cbIncludeStroke)

            val cbTwoWay = android.widget.CheckBox(this@EditorActivity).apply {
                text = "Two Way"
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                isChecked = stylableLayer.isMotionShadowTwoWay
                buttonTintList = android.content.res.ColorStateList.valueOf(Color.CYAN)
                setOnCheckedChangeListener { _, isChecked ->
                    stylableLayer.isMotionShadowTwoWay = isChecked
                    canvasView.invalidate()
                }
            }
            layout.addView(cbTwoWay)

            addView(layout)
        }

        val btnDrop = TextView(this).apply {
            text = "Drop Shadow"
            gravity = Gravity.CENTER
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            textSize = 14f
            setPadding(16, 16, 16, 16)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val btnMotion = TextView(this).apply {
            text = "Motion Shadow"
            gravity = Gravity.CENTER
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            textSize = 14f
            setPadding(16, 16, 16, 16)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        fun selectTab(isDrop: Boolean) {
            contentContainer.removeAllViews()
            contentContainer.addView(if (isDrop) dropShadowView else motionShadowView)

            stylableLayer.isMotionShadow = !isDrop
            canvasView.invalidate()

            if (isDrop) {
                btnDrop.setTextColor(Color.CYAN)
                btnDrop.alpha = 1.0f
                btnMotion.setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary))
                btnMotion.alpha = 0.6f
            } else {
                btnMotion.setTextColor(Color.CYAN)
                btnMotion.alpha = 1.0f
                btnDrop.setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary))
                btnDrop.alpha = 0.6f
            }
        }

        btnDrop.setOnClickListener { selectTab(true) }
        btnMotion.setOnClickListener { selectTab(false) }

        tabsLayout.addView(btnDrop)
        tabsLayout.addView(btnMotion)
        container.addView(tabsLayout)
        container.addView(contentContainer)

        val hasMotionShadow = stylableLayer.isMotionShadow && (stylableLayer.motionShadowDistance > 0f || stylableLayer.motionShadowThickness > 0f)
        selectTab(!hasMotionShadow)
    }

    private fun showGradationControls() {
        val container = prepareContainer()
        val layer = canvasView.getSelectedLayer() ?: return
        val stylableLayer = layer as? StylableLayer ?: return
        val isGradationMode = canvasView.currentModeName() == "GRADATION"

        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val mainLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 16, 16, 16)
        }

        // Enter Gradation Mode Button
        val btnGradMode = android.widget.Button(this).apply {
            text = if (canvasView.currentModeName() == "GRADATION") "Exit Gradation Mode" else "Enter Gradation Mode"
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            background = GradientDrawable().apply {
                setColor(if (canvasView.currentModeName() == "GRADATION") Color.CYAN else com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor)); setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                cornerRadius = dpToPx(8).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(0, 0, 0, 16)
            }
            setOnClickListener {
                val isActive = canvasView.currentModeName() == "GRADATION"
                canvasView.setGradationMode(!isActive)
                if (!isActive) {
                    canvasView.pendingGradientStart = stylableLayer.gradientStartColor
                    canvasView.pendingGradientEnd = stylableLayer.gradientEndColor
                    canvasView.pendingHasMiddleColor = stylableLayer.hasMiddleColor
                    canvasView.pendingGradientMiddleColor = stylableLayer.gradientMiddleColor
                    canvasView.targetGradientText = stylableLayer.isGradientText
                    canvasView.targetGradientStroke1 = stylableLayer.isGradientStroke1
                    canvasView.targetGradientStroke2 = stylableLayer.isGradientStroke2
                    canvasView.targetGradientStroke3 = stylableLayer.isGradientStroke3
                    canvasView.targetGradientShadow = stylableLayer.isGradientShadow
                }
                showGradationControls()
            }
        }
        mainLayout.addView(btnGradMode)

        // Collapsible Container for Targets & Options
        val collapsibleContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                cornerRadius = dpToPx(8).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(0, 0, 0, 16)
            }
        }

        val headerLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpToPx(12), dpToPx(10), dpToPx(12), dpToPx(10))
            isClickable = true
            isFocusable = true
        }

        val tvHeaderTitle = TextView(this).apply {
            text = "Targets & Options"
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val ivHeaderArrow = ImageView(this).apply {
            setImageResource(R.drawable.ic_expand_more)
            setColorFilter(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            layoutParams = LinearLayout.LayoutParams(dpToPx(20), dpToPx(20))
            rotation = if (isGradationOptionsExpanded) 180f else 0f
        }

        headerLayout.addView(tvHeaderTitle)
        headerLayout.addView(ivHeaderArrow)
        collapsibleContainer.addView(headerLayout)

        val contentLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpToPx(12), 0, dpToPx(12), dpToPx(8))
            visibility = if (isGradationOptionsExpanded) View.VISIBLE else View.GONE
        }

        headerLayout.setOnClickListener {
            android.transition.TransitionManager.beginDelayedTransition(mainLayout, android.transition.AutoTransition().apply {
                duration = 200
            })
            isGradationOptionsExpanded = !isGradationOptionsExpanded
            if (isGradationOptionsExpanded) {
                contentLayout.visibility = View.VISIBLE
                ivHeaderArrow.animate().rotation(180f).setDuration(200).start()
            } else {
                contentLayout.visibility = View.GONE
                ivHeaderArrow.animate().rotation(0f).setDuration(200).start()
            }
        }

        // Toggles for Text, 1st Stroke, 2nd Stroke, 3rd Stroke, Shadow
        val togglesLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, 8)
        }

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        fun createToggle(text: String, isChecked: Boolean, onChecked: (Boolean) -> Unit): android.widget.CheckBox {
            return android.widget.CheckBox(this).apply {
                setText(text)
                this.isChecked = isChecked
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                buttonTintList = android.content.res.ColorStateList.valueOf(Color.CYAN)
                setOnCheckedChangeListener { _, b -> onChecked(b) }
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
        }

        val layerIsGradientText = stylableLayer.isGradientText
        val layerIsGradientStroke1 = stylableLayer.isGradientStroke1
        val layerIsGradientStroke2 = stylableLayer.isGradientStroke2
        val layerIsGradientStroke3 = stylableLayer.isGradientStroke3
        val layerIsGradientShadow = stylableLayer.isGradientShadow

        row1.addView(createToggle(if (layer is ShapeLayer) "Fill" else "Text/Brush", if (isGradationMode) canvasView.targetGradientText else layerIsGradientText) { b ->
            if (isGradationMode) canvasView.targetGradientText = b else { stylableLayer.isGradientText = b; canvasView.invalidate() }
        })
        row1.addView(createToggle("1st Stroke", if (isGradationMode) canvasView.targetGradientStroke1 else layerIsGradientStroke1) { b ->
            if (isGradationMode) canvasView.targetGradientStroke1 = b else { stylableLayer.isGradientStroke1 = b; canvasView.invalidate() }
        })
        row1.addView(createToggle("2nd Stroke", if (isGradationMode) canvasView.targetGradientStroke2 else layerIsGradientStroke2) { b ->
            if (isGradationMode) canvasView.targetGradientStroke2 = b else { stylableLayer.isGradientStroke2 = b; canvasView.invalidate() }
        })

        row2.addView(createToggle("3rd Stroke", if (isGradationMode) canvasView.targetGradientStroke3 else layerIsGradientStroke3) { b ->
            if (isGradationMode) canvasView.targetGradientStroke3 = b else { stylableLayer.isGradientStroke3 = b; canvasView.invalidate() }
        })
        row2.addView(createToggle("Shadow", if (isGradationMode) canvasView.targetGradientShadow else layerIsGradientShadow) { b ->
            if (isGradationMode) canvasView.targetGradientShadow = b else { stylableLayer.isGradientShadow = b; canvasView.invalidate() }
        })
        row2.addView(FrameLayout(this).apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })

        togglesLayout.addView(row1)
        togglesLayout.addView(row2)

        contentLayout.addView(togglesLayout)

        // Auto Gradation
        val isLayerGradient = stylableLayer.isGradient
        if (!isGradationMode && !isLayerGradient) {
            val autoGradationToggleLayout = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, 0, 8)
            }
            val chkAutoGradation = android.widget.CheckBox(this).apply {
                setText("Auto Gradation")
                isChecked = false
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                buttonTintList = android.content.res.ColorStateList.valueOf(Color.CYAN)
                setOnCheckedChangeListener { _, b ->
                    if (b) {
                        val baseColor = stylableLayer.color
                        val hsv = FloatArray(3)
                        android.graphics.Color.colorToHSV(baseColor, hsv)

                        // Darker start color
                        val hsvStart = hsv.clone()
                        hsvStart[2] = (hsvStart[2] * 0.5f).coerceIn(0f, 1f)
                        val startColor = android.graphics.Color.HSVToColor(hsvStart)

                        // Lighter end color
                        val hsvEnd = hsv.clone()
                        hsvEnd[1] = (hsvEnd[1] * 0.5f).coerceIn(0f, 1f)
                        hsvEnd[2] = (hsvEnd[2] + (1f - hsvEnd[2]) * 0.5f).coerceIn(0f, 1f)
                        val endColor = android.graphics.Color.HSVToColor(hsvEnd)

                        stylableLayer.gradientStartColor = startColor
                        stylableLayer.gradientEndColor = endColor
                        stylableLayer.isGradient = true

                        canvasView.invalidate()
                        showGradationControls()
                    }
                }
            }
            autoGradationToggleLayout.addView(chkAutoGradation)
            contentLayout.addView(autoGradationToggleLayout)
        }

        // Middle Color Toggle
        val hasMiddleColorCurrent = if (isGradationMode) canvasView.pendingHasMiddleColor else stylableLayer.hasMiddleColor
        val middleColorToggleLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 8)
        }
        val chkMiddleColor = android.widget.CheckBox(this).apply {
            setText("Middle Color")
            isChecked = hasMiddleColorCurrent
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            buttonTintList = android.content.res.ColorStateList.valueOf(Color.CYAN)
            setOnCheckedChangeListener { _, b ->
                if (isGradationMode) {
                    canvasView.pendingHasMiddleColor = b
                } else {
                    stylableLayer.hasMiddleColor = b
                    if (!stylableLayer.isGradient) stylableLayer.isGradient = true
                }
                canvasView.invalidate()
                showGradationControls()
            }
        }
        middleColorToggleLayout.addView(chkMiddleColor)
        contentLayout.addView(middleColorToggleLayout)

        collapsibleContainer.addView(contentLayout)
        mainLayout.addView(collapsibleContainer)

        // Start Color
        mainLayout.addView(TextView(this).apply { text = "Start Color"; setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary)) })
        mainLayout.addView(createColorScroll(if (isGradationMode) canvasView.pendingGradientStart else stylableLayer.gradientStartColor,
             { c ->
                 if (isGradationMode) {
                     canvasView.pendingGradientStart = c
                     canvasView.invalidate()
                 } else {
                     stylableLayer.gradientStartColor = c
                     if (!stylableLayer.isGradient) stylableLayer.isGradient = true
                     canvasView.invalidate()
                 }
                 showGradationControls()
             },
             {
                 val current = if (isGradationMode) canvasView.pendingGradientStart else stylableLayer.gradientStartColor
                 showColorWheelDialogForProperty(current) { c ->
                     if (isGradationMode) {
                         canvasView.pendingGradientStart = c
                         canvasView.invalidate()
                     } else {
                         stylableLayer.gradientStartColor = c
                         if (!stylableLayer.isGradient) stylableLayer.isGradient = true
                         canvasView.invalidate()
                     }
                     showGradationControls()
                 }
             }
        ))

        val (pStart, pMid, pEnd) = com.astral.typer.utils.GradationHelper.getSafePortions(
            hasMiddleColorCurrent,
            if (isGradationMode) canvasView.pendingGradientStartPos else stylableLayer.gradientStartPos,
            if (isGradationMode) canvasView.pendingGradientMiddlePos else stylableLayer.gradientMiddlePos,
            if (isGradationMode) canvasView.pendingGradientEndPos else stylableLayer.gradientEndPos
        )

        val initialStartProgress = (pStart * 100f).toInt().coerceIn(0, 100)
        val startPosSlider = createSlider("Start Dominance: $initialStartProgress%", initialStartProgress, 100) { }

        val initialMiddleProgress = (pMid * 100f).toInt().coerceIn(0, 100)
        val middlePosSlider = if (hasMiddleColorCurrent) {
            createSlider("Middle Dominance: $initialMiddleProgress%", initialMiddleProgress, 100) { }
        } else {
            null
        }

        val initialEndProgress = (pEnd * 100f).toInt().coerceIn(0, 100)
        val endPosSlider = createSlider("End Dominance: $initialEndProgress%", initialEndProgress, 100) { }

        // Local function to apply change to segment portions and update sliders/labels
        var isUpdatingSliders = false
        val applyPortionChange = { changedIndex: Int, progress: Int, fromUser: Boolean ->
            if (fromUser && !isUpdatingSliders) {
                isUpdatingSliders = true
                val pNew = progress / 100f
                var newStart = pStart
                var newMid = pMid
                var newEnd = pEnd

                // Read current helper portions
                val (currStart, currMid, currEnd) = com.astral.typer.utils.GradationHelper.getSafePortions(
                    hasMiddleColorCurrent,
                    if (isGradationMode) canvasView.pendingGradientStartPos else stylableLayer.gradientStartPos,
                    if (isGradationMode) canvasView.pendingGradientMiddlePos else stylableLayer.gradientMiddlePos,
                    if (isGradationMode) canvasView.pendingGradientEndPos else stylableLayer.gradientEndPos
                )

                if (hasMiddleColorCurrent) {
                    val r = 1.0f - pNew
                    when (changedIndex) {
                        0 -> { // Start changed
                            newStart = pNew
                            val otherSum = currMid + currEnd
                            if (otherSum > 0.001f) {
                                newMid = r * (currMid / otherSum)
                                newEnd = r * (currEnd / otherSum)
                            } else {
                                newMid = r / 2f
                                newEnd = r / 2f
                            }
                        }
                        1 -> { // Middle changed
                            newMid = pNew
                            val otherSum = currStart + currEnd
                            if (otherSum > 0.001f) {
                                newStart = r * (currStart / otherSum)
                                newEnd = r * (currEnd / otherSum)
                            } else {
                                newStart = r / 2f
                                newEnd = r / 2f
                            }
                        }
                        2 -> { // End changed
                            newEnd = pNew
                            val otherSum = currStart + currMid
                            if (otherSum > 0.001f) {
                                newStart = r * (currStart / otherSum)
                                newMid = r * (currMid / otherSum)
                            } else {
                                newStart = r / 2f
                                newMid = r / 2f
                            }
                        }
                    }
                } else {
                    // Only Start and End
                    val r = 1.0f - pNew
                    when (changedIndex) {
                        0 -> {
                            newStart = pNew
                            newEnd = r
                        }
                        2 -> {
                            newEnd = pNew
                            newStart = r
                        }
                    }
                }

                // Keep them in range and let them sum to 1.0 (normalize)
                val sum = if (hasMiddleColorCurrent) newStart + newMid + newEnd else newStart + newEnd
                if (sum > 0f) {
                    newStart /= sum
                    if (hasMiddleColorCurrent) newMid /= sum
                    newEnd /= sum
                }

                // Save new values
                if (isGradationMode) {
                    canvasView.pendingGradientStartPos = newStart
                    if (hasMiddleColorCurrent) canvasView.pendingGradientMiddlePos = newMid
                    canvasView.pendingGradientEndPos = newEnd
                } else {
                    stylableLayer.gradientStartPos = newStart
                    if (hasMiddleColorCurrent) stylableLayer.gradientMiddlePos = newMid
                    stylableLayer.gradientEndPos = newEnd
                }

                // Update seekbars and labels programmatically
                val startProgress = (newStart * 100f).toInt().coerceIn(0, 100)
                val midProgress = (newMid * 100f).toInt().coerceIn(0, 100)
                val endProgress = (newEnd * 100f).toInt().coerceIn(0, 100)

                startPosSlider.findViewWithTag<SeekBar>("SLIDER_BAR")?.progress = startProgress
                startPosSlider.findViewWithTag<TextView>("SLIDER_LABEL")?.text = "Start Dominance: $startProgress%"

                if (hasMiddleColorCurrent) {
                    middlePosSlider?.findViewWithTag<SeekBar>("SLIDER_BAR")?.progress = midProgress
                    middlePosSlider?.findViewWithTag<TextView>("SLIDER_LABEL")?.text = "Middle Dominance: $midProgress%"
                }

                endPosSlider.findViewWithTag<SeekBar>("SLIDER_BAR")?.progress = endProgress
                endPosSlider.findViewWithTag<TextView>("SLIDER_LABEL")?.text = "End Dominance: $endProgress%"

                canvasView.invalidate()
                isUpdatingSliders = false
            }
        }

        startPosSlider.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                applyPortionChange(0, p, b)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        mainLayout.addView(startPosSlider)

        // Middle Color palette (Only if active/hasMiddleColorCurrent is true)
        if (hasMiddleColorCurrent) {
            mainLayout.addView(TextView(this).apply { text = "Middle Color"; setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary)); setPadding(0,16,0,0) })
            mainLayout.addView(createColorScroll(if (isGradationMode) canvasView.pendingGradientMiddleColor else stylableLayer.gradientMiddleColor,
                 { c ->
                     if (isGradationMode) {
                         canvasView.pendingGradientMiddleColor = c
                         canvasView.invalidate()
                     } else {
                         stylableLayer.gradientMiddleColor = c
                         if (!stylableLayer.isGradient) stylableLayer.isGradient = true
                         canvasView.invalidate()
                     }
                     showGradationControls()
                 },
                 {
                     val current = if (isGradationMode) canvasView.pendingGradientMiddleColor else stylableLayer.gradientMiddleColor
                     showColorWheelDialogForProperty(current) { c ->
                         if (isGradationMode) {
                             canvasView.pendingGradientMiddleColor = c
                             canvasView.invalidate()
                         } else {
                             stylableLayer.gradientMiddleColor = c
                             if (!stylableLayer.isGradient) stylableLayer.isGradient = true
                             canvasView.invalidate()
                         }
                         showGradationControls()
                     }
                 }
            ))

            middlePosSlider?.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                    applyPortionChange(1, p, b)
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
            if (middlePosSlider != null) {
                mainLayout.addView(middlePosSlider)
            }
        }

        // End Color
        mainLayout.addView(TextView(this).apply { text = "End Color"; setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary)); setPadding(0,16,0,0) })
        mainLayout.addView(createColorScroll(if (isGradationMode) canvasView.pendingGradientEnd else stylableLayer.gradientEndColor,
             { c ->
                 if (isGradationMode) {
                     canvasView.pendingGradientEnd = c
                     canvasView.invalidate()
                 } else {
                     stylableLayer.gradientEndColor = c
                     if (!stylableLayer.isGradient) stylableLayer.isGradient = true
                     canvasView.invalidate()
                 }
                 showGradationControls()
             },
             {
                 val current = if (isGradationMode) canvasView.pendingGradientEnd else stylableLayer.gradientEndColor
                 showColorWheelDialogForProperty(current) { c ->
                     if (isGradationMode) {
                         canvasView.pendingGradientEnd = c
                         canvasView.invalidate()
                     } else {
                         stylableLayer.gradientEndColor = c
                         if (!stylableLayer.isGradient) stylableLayer.isGradient = true
                         canvasView.invalidate()
                     }
                     showGradationControls()
                 }
             }
        ))

        endPosSlider.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                applyPortionChange(2, p, b)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        mainLayout.addView(endPosSlider)

        // Strength
        if (!isGradationMode) {
            val currentStrength = stylableLayer.gradientStrength
            val initialStrengthProgress = (currentStrength * 100f).toInt().coerceIn(0, 200)

            val strengthLabelText = when {
                initialStrengthProgress < 100 -> "Gradation Strength: Low"
                initialStrengthProgress == 100 -> "Gradation Strength: As Defined"
                else -> "Gradation Strength: High"
            }

            val strengthSlider = createSlider(strengthLabelText, initialStrengthProgress, 200) {
                val newStrength = it / 100f
                stylableLayer.gradientStrength = newStrength
                canvasView.invalidate()
            }
            val strengthLabel = strengthSlider.findViewWithTag<TextView>("SLIDER_LABEL")
            strengthSlider.findViewWithTag<SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                    val newStrength = p / 100f
                    stylableLayer.gradientStrength = newStrength
                    strengthLabel?.text = when {
                        p < 100 -> "Gradation Strength: Low"
                        p == 100 -> "Gradation Strength: As Defined"
                        else -> "Gradation Strength: High"
                    }
                    canvasView.invalidate()
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
            mainLayout.addView(strengthSlider)
        }

        // Angle
        if (!isGradationMode) {
            val currentGradAngle = stylableLayer.gradientAngle
            val angleSlider = createSlider("Gradient Angle: ${currentGradAngle}°", currentGradAngle, 360) {
                 stylableLayer.gradientAngle = it
                 canvasView.invalidate()
            }
            val angleLabel = angleSlider.findViewWithTag<TextView>("SLIDER_LABEL")
            val angleSeekBar = angleSlider.findViewWithTag<SeekBar>("SLIDER_BAR")
            angleSeekBar?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                    stylableLayer.gradientAngle = p
                    angleLabel?.text = "Gradient Angle: $p°"
                    canvasView.invalidate()
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
            mainLayout.addView(angleSlider)

            // Arrow Shortcut Buttons
            val arrowsLayout = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(0, 16, 0, 16)
            }
            val createArrowButton = { text: String, targetAngle: Int ->
                android.widget.Button(this).apply {
                    this.text = text
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                    background = GradientDrawable().apply {
                        setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                    setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                    cornerRadius = dpToPx(8).toFloat()
                    }
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        setMargins(8, 0, 8, 0)
                    }
                    setOnClickListener {
                        stylableLayer.gradientAngle = targetAngle
                        angleSeekBar?.progress = targetAngle
                        angleLabel?.text = "Gradient Angle: $targetAngle°"
                        canvasView.invalidate()
                    }
                }
            }
            arrowsLayout.addView(createArrowButton("←", 0))
            arrowsLayout.addView(createArrowButton("↑", 90))
            arrowsLayout.addView(createArrowButton("→", 180))
            arrowsLayout.addView(createArrowButton("↓", 270))
            mainLayout.addView(arrowsLayout)
        }

        scroll.addView(mainLayout)
        container.addView(scroll)
    }

    private fun showStrokeMenu() {
        val container = prepareContainer()
        val layer = canvasView.getSelectedLayer() ?: return
        val stylableLayer = layer as? StylableLayer ?: return

        val scroll = ScrollView(this).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        val mainLayout = LinearLayout(this).apply {
             orientation = LinearLayout.VERTICAL
             layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        if (layer is TextLayer) {
            mainLayout.addView(createInputView(layer, false))
        }

        val activeStrokeColor = activeEditText?.let { et ->
            if (et.selectionStart != et.selectionEnd) {
                et.editableText.getSpans(et.selectionStart, et.selectionEnd, com.astral.typer.utils.StrokeSpan::class.java).firstOrNull()?.strokeColor
            } else null
        } ?: stylableLayer.strokeColor

        // ==================== 1st Stroke ====================
        val colorList = createColorScroll(activeStrokeColor,
             { c ->
                 val et = activeEditText
                 if (et != null && et.selectionStart != et.selectionEnd && layer is TextLayer) {
                     val spans = et.editableText.getSpans(et.selectionStart, et.selectionEnd, com.astral.typer.utils.StrokeSpan::class.java)
                     val existingSpan = spans.firstOrNull()
                     if (existingSpan != null && existingSpan.strokeColor == c && existingSpan.strokeWidth > 0f) {
                         for (s in spans) et.editableText.removeSpan(s)
                         layer.text = buildLayerTextFromEditable(et.editableText)
                         canvasView.invalidate()
                     } else {
                         val w = existingSpan?.strokeWidth ?: (if (stylableLayer.strokeWidth > 0f) stylableLayer.strokeWidth else 5f)
                         applySpanToSelection(com.astral.typer.utils.StrokeSpan(c, w))
                     }
                 } else {
                     if (stylableLayer.strokeColor == c && stylableLayer.strokeWidth > 0) stylableLayer.strokeWidth = 0f
                     else { stylableLayer.strokeColor = c; if (stylableLayer.strokeWidth == 0f) stylableLayer.strokeWidth = 5f }
                     canvasView.invalidate()
                 }
                 showStrokeMenu()
             },
             {
                 val currentColor = activeEditText?.let { et ->
                     if (et.selectionStart != et.selectionEnd) {
                         et.editableText.getSpans(et.selectionStart, et.selectionEnd, com.astral.typer.utils.StrokeSpan::class.java).firstOrNull()?.strokeColor
                     } else null
                 } ?: stylableLayer.strokeColor
                 showColorWheelDialogForProperty(currentColor) { c ->
                     val et = activeEditText
                     if (et != null && et.selectionStart != et.selectionEnd && layer is TextLayer) {
                         val existingSpan = et.editableText.getSpans(et.selectionStart, et.selectionEnd, com.astral.typer.utils.StrokeSpan::class.java).firstOrNull()
                         val w = existingSpan?.strokeWidth ?: (if (stylableLayer.strokeWidth > 0f) stylableLayer.strokeWidth else 5f)
                         applySpanToSelection(com.astral.typer.utils.StrokeSpan(c, w))
                     } else {
                         stylableLayer.strokeColor = c; if (stylableLayer.strokeWidth == 0f) stylableLayer.strokeWidth = 5f
                         canvasView.invalidate()
                     }
                     showStrokeMenu()
                 }
             }
        )
        mainLayout.addView(colorList)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(16, 8, 16, 8)
        }

        val tvLabel = TextView(this).apply {
            text = "Stroke Width"
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary))
            textSize = 14f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val etForWidth = activeEditText
        val isSelectionActive = etForWidth != null && etForWidth.selectionStart != etForWidth.selectionEnd && layer is TextLayer
        val currentStrokeSpan = if (isSelectionActive) etForWidth!!.editableText.getSpans(etForWidth.selectionStart, etForWidth.selectionEnd, com.astral.typer.utils.StrokeSpan::class.java).firstOrNull() else null
        val currentStrokeWidth = if (isSelectionActive) (currentStrokeSpan?.strokeWidth ?: stylableLayer.strokeWidth) else stylableLayer.strokeWidth
        val tvValue = TextView(this).apply {
            tag = "STROKE_WIDTH_VAL"
            text = "${currentStrokeWidth.toInt()} pt"
            setTextColor(Color.CYAN)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dpToPx(80), ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        val btnMinus = TextView(this).apply {
            text = "-"
            textSize = 18f
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                cornerRadius = dpToPx(4).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(dpToPx(40), dpToPx(30))
            setOnClickListener {
                val etCurrent = activeEditText
                if (etCurrent != null && etCurrent.selectionStart != etCurrent.selectionEnd && layer is TextLayer) {
                    val span = etCurrent.editableText.getSpans(etCurrent.selectionStart, etCurrent.selectionEnd, com.astral.typer.utils.StrokeSpan::class.java).firstOrNull()
                    val currentColor = span?.strokeColor ?: stylableLayer.strokeColor
                    val curW = span?.strokeWidth ?: stylableLayer.strokeWidth
                    val newW = (curW - 1).coerceAtLeast(0f)
                    if (newW == 0f) {
                        for (s in etCurrent.editableText.getSpans(etCurrent.selectionStart, etCurrent.selectionEnd, com.astral.typer.utils.StrokeSpan::class.java)) {
                            etCurrent.editableText.removeSpan(s)
                        }
                        layer.text = buildLayerTextFromEditable(etCurrent.editableText)
                        canvasView.invalidate()
                    } else {
                        applySpanToSelection(com.astral.typer.utils.StrokeSpan(currentColor, newW))
                    }
                    tvValue.text = "${newW.toInt()} pt"
                } else {
                    stylableLayer.strokeWidth = (stylableLayer.strokeWidth - 1).coerceAtLeast(0f)
                    tvValue.text = "${stylableLayer.strokeWidth.toInt()} pt"
                    canvasView.invalidate()
                }
            }
        }

        val btnPlus = TextView(this).apply {
            text = "+"
            textSize = 18f
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                cornerRadius = dpToPx(4).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(dpToPx(40), dpToPx(30))
            setOnClickListener {
                val etCurrent = activeEditText
                if (etCurrent != null && etCurrent.selectionStart != etCurrent.selectionEnd && layer is TextLayer) {
                    val span = etCurrent.editableText.getSpans(etCurrent.selectionStart, etCurrent.selectionEnd, com.astral.typer.utils.StrokeSpan::class.java).firstOrNull()
                    val currentColor = span?.strokeColor ?: stylableLayer.strokeColor
                    val curW = span?.strokeWidth ?: (if (stylableLayer.strokeWidth > 0f) stylableLayer.strokeWidth else 0f)
                    val newW = curW + 1
                    applySpanToSelection(com.astral.typer.utils.StrokeSpan(currentColor, newW))
                    tvValue.text = "${newW.toInt()} pt"
                } else {
                    stylableLayer.strokeWidth += 1
                    tvValue.text = "${stylableLayer.strokeWidth.toInt()} pt"
                    canvasView.invalidate()
                }
            }
        }

        row.addView(tvLabel)
        row.addView(btnMinus)
        row.addView(tvValue)
        row.addView(btnPlus)
        mainLayout.addView(row)

        // ==================== Checkbox for 2nd Stroke ====================
        val cb2ndStroke = android.widget.CheckBox(this).apply {
            text = "2nd Stroke"
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            isChecked = stylableLayer.doubleStrokeWidth > 0f
            setPadding(16, 8, 16, 8)
            setOnCheckedChangeListener { _, isChecked ->
                if (isChecked) {
                    if (stylableLayer.strokeWidth <= 0f) {
                        stylableLayer.strokeWidth = 5f
                    }
                    if (stylableLayer.doubleStrokeWidth == 0f) {
                        stylableLayer.doubleStrokeWidth = 5f
                    }
                } else {
                    stylableLayer.doubleStrokeWidth = 0f
                    stylableLayer.tripleStrokeWidth = 0f
                }
                canvasView.invalidate()
                showStrokeMenu()
            }
        }
        mainLayout.addView(cb2ndStroke)

        if (stylableLayer.doubleStrokeWidth > 0f) {
            val layout2nd = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 0, 0, 8)
            }

            val colorList2nd = createColorScroll(stylableLayer.doubleStrokeColor,
                 { c ->
                     stylableLayer.doubleStrokeColor = c
                     if (stylableLayer.doubleStrokeWidth == 0f) stylableLayer.doubleStrokeWidth = 5f
                     canvasView.invalidate()
                     showStrokeMenu()
                 },
                 { showColorWheelDialogForProperty(stylableLayer.doubleStrokeColor) { c ->
                     stylableLayer.doubleStrokeColor = c
                     if (stylableLayer.doubleStrokeWidth == 0f) stylableLayer.doubleStrokeWidth = 5f
                     canvasView.invalidate()
                     showStrokeMenu()
                 } }
            )
            layout2nd.addView(colorList2nd)

            val row2nd = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(16, 8, 16, 8)
            }

            val tvLabel2nd = TextView(this).apply {
                text = "2nd Stroke Width"
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary))
                textSize = 14f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }

            val tvValue2nd = TextView(this).apply {
                text = "${stylableLayer.doubleStrokeWidth.toInt()} pt"
                setTextColor(Color.CYAN)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dpToPx(80), ViewGroup.LayoutParams.WRAP_CONTENT)
            }

            val btnMinus2nd = TextView(this).apply {
                text = "-"
                textSize = 18f
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                cornerRadius = dpToPx(4).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(dpToPx(40), dpToPx(30))
                setOnClickListener {
                    stylableLayer.doubleStrokeWidth = (stylableLayer.doubleStrokeWidth - 1).coerceAtLeast(0f)
                    tvValue2nd.text = "${stylableLayer.doubleStrokeWidth.toInt()} pt"
                    canvasView.invalidate()
                }
            }

            val btnPlus2nd = TextView(this).apply {
                text = "+"
                textSize = 18f
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                cornerRadius = dpToPx(4).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(dpToPx(40), dpToPx(30))
                setOnClickListener {
                    stylableLayer.doubleStrokeWidth += 1
                    tvValue2nd.text = "${stylableLayer.doubleStrokeWidth.toInt()} pt"
                    canvasView.invalidate()
                }
            }

            row2nd.addView(tvLabel2nd)
            row2nd.addView(btnMinus2nd)
            row2nd.addView(tvValue2nd)
            row2nd.addView(btnPlus2nd)
            layout2nd.addView(row2nd)

            mainLayout.addView(layout2nd)
        }

        // ==================== Checkbox for 3rd Stroke ====================
        val cb3rdStroke = android.widget.CheckBox(this).apply {
            text = "3rd Stroke"
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            isChecked = stylableLayer.tripleStrokeWidth > 0f
            setPadding(16, 8, 16, 8)
            setOnCheckedChangeListener { _, isChecked ->
                if (isChecked) {
                    if (stylableLayer.strokeWidth <= 0f) {
                        stylableLayer.strokeWidth = 5f
                    }
                    if (stylableLayer.doubleStrokeWidth <= 0f) {
                        stylableLayer.doubleStrokeWidth = 5f
                    }
                    if (stylableLayer.tripleStrokeWidth == 0f) {
                        stylableLayer.tripleStrokeWidth = 5f
                    }
                } else {
                    stylableLayer.tripleStrokeWidth = 0f
                }
                canvasView.invalidate()
                showStrokeMenu()
            }
        }
        mainLayout.addView(cb3rdStroke)

        if (stylableLayer.tripleStrokeWidth > 0f) {
            val layout3rd = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 0, 0, 8)
            }

            val colorList3rd = createColorScroll(stylableLayer.tripleStrokeColor,
                 { c ->
                     stylableLayer.tripleStrokeColor = c
                     if (stylableLayer.tripleStrokeWidth == 0f) stylableLayer.tripleStrokeWidth = 5f
                     canvasView.invalidate()
                     showStrokeMenu()
                 },
                 { showColorWheelDialogForProperty(stylableLayer.tripleStrokeColor) { c ->
                     stylableLayer.tripleStrokeColor = c
                     if (stylableLayer.tripleStrokeWidth == 0f) stylableLayer.tripleStrokeWidth = 5f
                     canvasView.invalidate()
                     showStrokeMenu()
                 } }
            )
            layout3rd.addView(colorList3rd)

            val row3rd = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(16, 8, 16, 8)
            }

            val tvLabel3rd = TextView(this).apply {
                text = "3rd Stroke Width"
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary))
                textSize = 14f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }

            val tvValue3rd = TextView(this).apply {
                text = "${stylableLayer.tripleStrokeWidth.toInt()} pt"
                setTextColor(Color.CYAN)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dpToPx(80), ViewGroup.LayoutParams.WRAP_CONTENT)
            }

            val btnMinus3rd = TextView(this).apply {
                text = "-"
                textSize = 18f
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                cornerRadius = dpToPx(4).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(dpToPx(40), dpToPx(30))
                setOnClickListener {
                    stylableLayer.tripleStrokeWidth = (stylableLayer.tripleStrokeWidth - 1).coerceAtLeast(0f)
                    tvValue3rd.text = "${stylableLayer.tripleStrokeWidth.toInt()} pt"
                    canvasView.invalidate()
                }
            }

            val btnPlus3rd = TextView(this).apply {
                text = "+"
                textSize = 18f
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                cornerRadius = dpToPx(4).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(dpToPx(40), dpToPx(30))
                setOnClickListener {
                    stylableLayer.tripleStrokeWidth += 1
                    tvValue3rd.text = "${stylableLayer.tripleStrokeWidth.toInt()} pt"
                    canvasView.invalidate()
                }
            }

            row3rd.addView(tvLabel3rd)
            row3rd.addView(btnMinus3rd)
            row3rd.addView(tvValue3rd)
            row3rd.addView(btnPlus3rd)
            layout3rd.addView(row3rd)

            mainLayout.addView(layout3rd)
        }

        // ==================== Checkbox for Rough Stroke ====================
        val roughnessSliderLayout = createSlider("Roughness: ${stylableLayer.roughStrokeRoughness.toInt()}", stylableLayer.roughStrokeRoughness.toInt().coerceIn(1, 50), 50) { progress ->
            val actualProgress = if (progress < 1) 1 else progress
            stylableLayer.roughStrokeRoughness = actualProgress.toFloat()
            canvasView.invalidate()
        }
        val roughnessTv = roughnessSliderLayout.findViewWithTag<android.widget.TextView>("SLIDER_LABEL")
        roughnessSliderLayout.findViewWithTag<android.widget.SeekBar>("SLIDER_BAR")?.setOnSeekBarChangeListener(object: android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: android.widget.SeekBar?, p: Int, b: Boolean) {
                val actualProgress = if (p < 1) 1 else p
                stylableLayer.roughStrokeRoughness = actualProgress.toFloat()
                roughnessTv?.text = "Roughness: $actualProgress"
                canvasView.invalidate()
            }
            override fun onStartTrackingTouch(s: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(s: android.widget.SeekBar?) {}
        })

        val cbRoughStroke = android.widget.CheckBox(this).apply {
            text = "Rough Stroke"
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            isChecked = stylableLayer.isRoughStroke
            setPadding(16, 8, 16, 8)
            setOnCheckedChangeListener { _, isChecked ->
                stylableLayer.isRoughStroke = isChecked
                roughnessSliderLayout.visibility = if (isChecked) android.view.View.VISIBLE else android.view.View.GONE
                canvasView.invalidate()
            }
        }
        mainLayout.addView(cbRoughStroke)

        roughnessSliderLayout.visibility = if (stylableLayer.isRoughStroke) android.view.View.VISIBLE else android.view.View.GONE
        mainLayout.addView(roughnessSliderLayout)



        scroll.addView(mainLayout)
        container.addView(scroll)
    }

    private fun showDoubleStrokeMenu() {
        showStrokeMenu()
    }

    private fun showColorWheelDialog(layer: TextLayer) {
        showColorWheelDialogForProperty(layer.color) { color ->
             val et = activeEditText
             if (et != null && et.selectionStart != et.selectionEnd) {
                applySpanToSelection(ForegroundColorSpan(color))
             } else {
                layer.color = color
                layer.isGradient = false
                canvasView.invalidate()
             }
        }
    }

    private fun showColorWheelDialogForProperty(initialColor: Int, applyColor: (Int) -> Unit) {
        ColorPickerHelper.showColorPickerDialog(
            this,
            initialColor,
            applyColor
        )
    }

    private fun showWarpMenu() {
        val container = prepareContainer()
        val layer = canvasView.getSelectedLayer() ?: return
        val stylableLayer = layer as? StylableLayer ?: return

        if (layer is TextLayer) {
            layer.selectedWarpIndex = -1
        }

        toggleWarpMode(true)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 8, 16, 8)
        }

        val isWarpPresetDisabled = getSharedPreferences("settings_prefs", MODE_PRIVATE).getBoolean("disable_warp_preset", false)

        if (!isWarpPresetDisabled) {
            // Warp Presets Horizontal Container
            val presetsContainer = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, 0, 8)
            }

            val cardBgColor = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this, com.astral.typer.R.attr.appCardBgColor)
            val borderColor = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this, com.astral.typer.R.attr.appCardBorderColor)
            val textColorPrimary = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this, com.astral.typer.R.attr.appTextColorPrimary)

            // "+ Save Preset" Button
            val saveCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dpToPx(6), dpToPx(6), dpToPx(6), dpToPx(6))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(dpToPx(4), 0, dpToPx(4), 0)
                }
                background = GradientDrawable().apply {
                    setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                    setStroke(dpToPx(1), borderColor)
                    cornerRadius = dpToPx(8).toFloat()
                }

                val tvPlus = TextView(this@EditorActivity).apply {
                    text = "+"
                    textSize = 24f
                    setTextColor(textColorPrimary)
                    gravity = Gravity.CENTER
                }
                val tvSave = TextView(this@EditorActivity).apply {
                    text = "Save Preset"
                    textSize = 11f
                    setTextColor(textColorPrimary)
                    gravity = Gravity.CENTER
                }
                addView(tvPlus)
                addView(tvSave)

                setOnClickListener {
                    val currentMesh = stylableLayer.warpMesh
                    if (currentMesh == null) {
                        Toast.makeText(this@EditorActivity, "Please modify warp points first", Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    val input = EditText(this@EditorActivity).apply {
                        hint = "Preset Name"
                        setTextColor(textColorPrimary)
                        setHintTextColor(Color.GRAY)
                    }
                    android.app.AlertDialog.Builder(this@EditorActivity)
                        .setTitle("Save Custom Warp Preset")
                        .setView(input)
                        .setPositiveButton("Save") { _, _ ->
                            val name = input.text.toString().trim()
                            if (name.isNotEmpty()) {
                                com.astral.typer.utils.WarpPresetManager.addCustomPreset(
                                    this@EditorActivity,
                                    name,
                                    stylableLayer.warpRows,
                                    stylableLayer.warpCols,
                                    currentMesh,
                                    layer.getWidth().toFloat(),
                                    layer.getHeight().toFloat()
                                )
                                Toast.makeText(this@EditorActivity, "Preset Saved", Toast.LENGTH_SHORT).show()
                                showWarpMenu()
                            }
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            }
            presetsContainer.addView(saveCard)

            // RecyclerView for Warp Presets (Optimized with async loading & preview caching)
            val rvPresets = androidx.recyclerview.widget.RecyclerView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                layoutManager = androidx.recyclerview.widget.LinearLayoutManager(this@EditorActivity, androidx.recyclerview.widget.LinearLayoutManager.HORIZONTAL, false)
                adapter = WarpPresetAdapter(
                    context = this@EditorActivity,
                    scope = lifecycleScope,
                    presets = com.astral.typer.utils.WarpPresetManager.presets,
                    onApply = { preset ->
                        val w = layer.getWidth().toFloat()
                        val h = layer.getHeight().toFloat()
                        val res = preset.generateMesh(w, h)
                        stylableLayer.isWarp = true
                        stylableLayer.warpRows = res.rows
                        stylableLayer.warpCols = res.cols
                        stylableLayer.warpMesh = res.mesh.clone()
                        canvasView.invalidate()
                        showWarpMenu()
                    },
                    onLongClick = { _, preset ->
                        val options = if (preset.isCustom) arrayOf("Rename Preset", "Delete Preset") else arrayOf("Rename Preset")
                        android.app.AlertDialog.Builder(this@EditorActivity)
                            .setTitle(preset.name)
                            .setItems(options) { _, which ->
                                when (options[which]) {
                                    "Rename Preset" -> {
                                        val input = EditText(this@EditorActivity).apply {
                                            setText(preset.name)
                                            setTextColor(textColorPrimary)
                                        }
                                        android.app.AlertDialog.Builder(this@EditorActivity)
                                            .setTitle("Rename Preset")
                                            .setView(input)
                                            .setPositiveButton("Save") { _, _ ->
                                                val newName = input.text.toString().trim()
                                                if (newName.isNotEmpty()) {
                                                    com.astral.typer.utils.WarpPresetManager.renamePreset(
                                                        this@EditorActivity,
                                                        preset.id,
                                                        newName
                                                    )
                                                    showWarpMenu()
                                                }
                                            }
                                            .setNegativeButton("Cancel", null)
                                            .show()
                                    }
                                    "Delete Preset" -> {
                                        android.app.AlertDialog.Builder(this@EditorActivity)
                                            .setTitle("Delete Preset")
                                            .setMessage("Delete '${preset.name}'?")
                                            .setPositiveButton("Delete") { _, _ ->
                                                com.astral.typer.utils.WarpPresetManager.deletePreset(
                                                    this@EditorActivity,
                                                    preset.id
                                                )
                                                showWarpMenu()
                                            }
                                            .setNegativeButton("Cancel", null)
                                            .show()
                                    }
                                }
                            }
                            .show()
                    }
                )
            }
            presetsContainer.addView(rvPresets)
            layout.addView(presetsContainer)
        }

        // Row/Col Controls
        val row = LinearLayout(this).apply {
             orientation = LinearLayout.HORIZONTAL
             gravity = Gravity.CENTER_VERTICAL
             setPadding(0, 8, 0, 8)
        }

        fun createCounter(label: String, value: Int, min: Int, onChange: (Int) -> Unit): View {
            val sub = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                gravity = Gravity.CENTER
            }
            val tv = TextView(this).apply { text = "$label: $value"; setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary)); textSize = 14f; setPadding(0,0,8,0) }
            val btnMinus = TextView(this).apply {
                text = "-"
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                textSize=20f
                setPadding(16,0,16,0)
                setOnClickListener { onChange((value - 1).coerceAtLeast(min)) }
            }
            val btnPlus = TextView(this).apply {
                text = "+"
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                textSize=20f
                setPadding(16,0,16,0)
                setOnClickListener { onChange(value + 1) }
            }
            sub.addView(btnMinus); sub.addView(tv); sub.addView(btnPlus)
            return sub
        }

        val layerWRows = stylableLayer.warpRows
        val layerWCols = stylableLayer.warpCols

        row.addView(createCounter("Rows", layerWRows, 1) {
            initWarpMesh(layer, it, stylableLayer.warpCols)
            canvasView.invalidate()
            showWarpMenu() // Refresh UI
        })

        row.addView(createCounter("Cols", layerWCols, 1) {
            initWarpMesh(layer, stylableLayer.warpRows, it)
            canvasView.invalidate()
            showWarpMenu() // Refresh UI
        })

        layout.addView(row)

        // Reset Button
        val btnReset = android.widget.Button(this).apply {
            text = "Reset Points"
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            background = GradientDrawable().apply {
                setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                    setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                    cornerRadius = dpToPx(8).toFloat()
            }
            setOnClickListener {
                initWarpMesh(layer, stylableLayer.warpRows, stylableLayer.warpCols, forceReset = true)
                canvasView.invalidate()
            }
        }
        layout.addView(btnReset)

        container.addView(layout)
    }

    private fun toggleWarpMode(enabled: Boolean) {
        val layer = canvasView.getSelectedLayer()
        if (layer is StylableLayer) {
            if (enabled) {
                layer.isWarp = true
                if (layer.warpMesh == null) initWarpMesh(layer as Layer, layer.warpRows, layer.warpCols)
            }
            canvasView.setWarpToolActive(enabled)
        }
    }

    private fun initWarpMesh(layer: Layer, rows: Int, cols: Int, forceReset: Boolean = false) {
         val w = layer.getWidth(); val h = layer.getHeight()
         val stylable = layer as? StylableLayer
         val oldMesh = stylable?.warpMesh
         val oldRows = stylable?.warpRows ?: rows
         val oldCols = stylable?.warpCols ?: cols
         val expectedOldSize = (oldRows + 1) * (oldCols + 1) * 2
         val hasOldMesh = !forceReset && oldMesh != null && oldRows >= 1 && oldCols >= 1 && oldMesh.size >= expectedOldSize

         val mesh = if (hasOldMesh) {
             com.astral.typer.utils.BezierWarpHelper.resampleBezierMesh(oldMesh!!, oldRows, oldCols, rows, cols)
         } else {
             val count = (rows + 1) * (cols + 1)
             val fresh = FloatArray(count * 2)
             var index = 0
             for (r in 0..rows) {
                 val v = r / rows.toFloat()
                 for (c in 0..cols) {
                     val u = c / cols.toFloat()
                     val x = -w / 2f + (w * u)
                     val y = -h / 2f + (h * v)
                     fresh[index++] = x; fresh[index++] = y
                 }
             }
             fresh
         }
         if (stylable != null) {
             stylable.warpMesh = mesh; stylable.warpRows = rows; stylable.warpCols = cols
             layer.updateDenseWarpMesh()
         }
    }

    private fun togglePuppetWarpMode(enabled: Boolean) {
        val layer = canvasView.getSelectedLayer()
        if (layer is StylableLayer) {
            if (enabled) {
                layer.isWarp = true
                if (layer is TextLayer) {
                    val targets = layer.getWarpTargets().filter { it.index != -1 }
                    if (targets.isNotEmpty() && (layer.selectedWarpIndex == -1 || targets.none { it.index == layer.selectedWarpIndex })) {
                        layer.selectedWarpIndex = targets[0].index
                    }
                    if (layer.warpMesh == null) {
                        layer.initWarpMeshForTarget(layer.selectedWarpIndex, layer.warpRows, layer.warpCols)
                    }
                }
            } else {
                if (layer is TextLayer) {
                    layer.selectedWarpIndex = -1
                }
            }
            canvasView.setWarpToolActive(enabled)
        }
    }

    private fun showPuppetWarpMenu(scrollY: Int = 0) {
        val container = prepareContainer()
        val layer = canvasView.getSelectedLayer() ?: return
        val textLayer = layer as? TextLayer ?: return

        togglePuppetWarpMode(true)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 8, 16, 8)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val title = TextView(this).apply {
            text = "Puppet Warp - Select Character:"
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            textSize = 14f
            setPadding(0, 0, 0, 8)
        }
        layout.addView(title)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        val grid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        var currentRow: LinearLayout? = null
        val targets = textLayer.getWarpTargets().filter { it.index != -1 }
        for ((idx, target) in targets.withIndex()) {
            if (idx % 6 == 0) {
                currentRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                }
                grid.addView(currentRow)
            }

            val btn = android.widget.Button(this).apply {
                text = target.label
                val isSelectedTarget = textLayer.selectedWarpIndex == target.index
                setTextColor(if (isSelectedTarget) Color.BLACK else com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                background = GradientDrawable().apply {
                    setColor(if (isSelectedTarget) Color.YELLOW else com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor)); setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                    cornerRadius = dpToPx(6).toFloat()
                }

                val params = LinearLayout.LayoutParams(
                    dpToPx(40),
                    dpToPx(40)
                ).apply {
                    setMargins(6, 6, 6, 6)
                }
                layoutParams = params

                setOnClickListener {
                    textLayer.selectedWarpIndex = target.index
                    if (textLayer.warpMesh == null) {
                        textLayer.initWarpMeshForTarget(target.index, textLayer.warpRows, textLayer.warpCols)
                    }
                    canvasView.invalidate()
                    showPuppetWarpMenu(scroll.scrollY)
                }
            }
            currentRow?.addView(btn)
        }
        scroll.addView(grid)
        layout.addView(scroll)
        if (scrollY > 0) {
            scroll.post { scroll.scrollTo(0, scrollY) }
        }

        if (textLayer.selectedWarpIndex != -1) {
            val controlRow = LinearLayout(this).apply {
                 orientation = LinearLayout.HORIZONTAL
                 gravity = Gravity.CENTER_VERTICAL
                 setPadding(0, 8, 0, 8)
            }

            fun createCounter(label: String, value: Int, min: Int, onChange: (Int) -> Unit): View {
                val sub = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    gravity = Gravity.CENTER
                }
                val tv = TextView(this).apply { text = "$label: $value"; setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary)); textSize = 14f; setPadding(0,0,8,0) }
                val btnMinus = TextView(this).apply {
                    text = "-"
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                    textSize = 20f
                    setPadding(16,0,16,0)
                    setOnClickListener { onChange((value - 1).coerceAtLeast(min)) }
                }
                val btnPlus = TextView(this).apply {
                    text = "+"
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                    textSize = 20f
                    setPadding(16,0,16,0)
                    setOnClickListener { onChange(value + 1) }
                }
                sub.addView(btnMinus); sub.addView(tv); sub.addView(btnPlus)
                return sub
            }

            val letterRows = textLayer.warpRows
            val letterCols = textLayer.warpCols

            controlRow.addView(createCounter("Rows", letterRows, 1) {
                textLayer.initWarpMeshForTarget(textLayer.selectedWarpIndex, it, textLayer.warpCols)
                canvasView.invalidate()
                showPuppetWarpMenu(scroll.scrollY)
            })

            controlRow.addView(createCounter("Cols", letterCols, 1) {
                textLayer.initWarpMeshForTarget(textLayer.selectedWarpIndex, textLayer.warpRows, it)
                canvasView.invalidate()
                showPuppetWarpMenu(scroll.scrollY)
            })

            layout.addView(controlRow)

            val btnReset = android.widget.Button(this).apply {
                text = "Reset Letter Points"
                setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                background = GradientDrawable().apply {
                    setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                    setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                    cornerRadius = dpToPx(8).toFloat()
                }
                setOnClickListener {
                    textLayer.initWarpMeshForTarget(textLayer.selectedWarpIndex, textLayer.warpRows, textLayer.warpCols, forceReset = true)
                    canvasView.invalidate()
                }
            }
            layout.addView(btnReset)
        }

        container.addView(layout)
    }

    private fun showPerspectiveMenu() {
        val layer = canvasView.getSelectedLayer()
        if (layer == null || layer !is StylableLayer) return
        togglePerspectiveMode(true)
        val container = prepareContainer()

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val btnReset = android.widget.Button(this).apply {
            text = "Reset"
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            background = GradientDrawable().apply {
                setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                cornerRadius = dpToPx(8).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(dpToPx(8), 0, dpToPx(8), 0)
            }
            setOnClickListener {
                val stylable = canvasView.getSelectedLayer() as? StylableLayer ?: return@setOnClickListener
                val layer = stylable as Layer
                initWarpMesh(layer, 1, 1, forceReset = true)
                canvasView.invalidate()
                Toast.makeText(this@EditorActivity, "Perspective Reset", Toast.LENGTH_SHORT).show()
            }
        }

        val btnSkew = android.widget.Button(this).apply {
            text = "Skew"
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(dpToPx(8), 0, dpToPx(8), 0)
            }
            val updateStyle = {
                val isActive = canvasView.isPerspectiveSkewMode
                if (isActive) {
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#00838F"))
                        setStroke(dpToPx(1), Color.CYAN)
                        cornerRadius = dpToPx(8).toFloat()
                    }
                    setTextColor(Color.WHITE)
                } else {
                    background = GradientDrawable().apply {
                        setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor))
                        setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor))
                        cornerRadius = dpToPx(8).toFloat()
                    }
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
                }
            }
            updateStyle()
            setOnClickListener {
                canvasView.setPerspectiveSkewMode(!canvasView.isPerspectiveSkewMode)
                updateStyle()
            }
        }

        layout.addView(btnReset)
        layout.addView(btnSkew)
        container.addView(layout)
    }

    private fun showSfxPresetPickerDialog() {
        com.astral.typer.utils.SfxPresetManager.init(this)
        val allPresets = com.astral.typer.utils.SfxPresetManager.getPresets()
        val folders = com.astral.typer.utils.SfxPresetManager.getFolders()

        if (allPresets.isEmpty()) {
            Toast.makeText(this, "Preset masih empty", Toast.LENGTH_SHORT).show()
            return
        }

        val mainLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        // Category Filter Chips ScrollView
        val chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(dpToPx(8), dpToPx(8), dpToPx(8), dpToPx(8))
        }
        val chipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        chipScroll.addView(chipRow)
        mainLayout.addView(chipScroll)

        var dialog: android.app.AlertDialog? = null

        fun createChip(
            title: String,
            isSelected: Boolean,
            onClick: () -> Unit
        ): TextView {
            return TextView(this).apply {
                text = title
                setPadding(dpToPx(12), dpToPx(6), dpToPx(12), dpToPx(6))
                textSize = 12.5f
                val activeBgColor = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBgColor)
                val activeTextColor = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary)
                val inactiveBgColor = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appSurfaceColor)
                val borderColor = com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appButtonBorderColor)

                setTextColor(activeTextColor)
                background = GradientDrawable().apply {
                    setColor(if (isSelected) activeBgColor else inactiveBgColor)
                    setStroke(dpToPx(1), if (isSelected) activeTextColor else borderColor)
                    cornerRadius = dpToPx(16).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(0, 0, dpToPx(6), 0)
                }
                setOnClickListener { onClick() }
            }
        }

        // "All" chip
        chipRow.addView(createChip("All", selectedSfxPresetFolderId == "ALL", onClick = {
            selectedSfxPresetFolderId = "ALL"
            dialog?.dismiss()
            showSfxPresetPickerDialog()
        }))

        // "Unassigned" chip
        chipRow.addView(createChip("Unassigned", selectedSfxPresetFolderId == "UNASSIGNED", onClick = {
            selectedSfxPresetFolderId = "UNASSIGNED"
            dialog?.dismiss()
            showSfxPresetPickerDialog()
        }))

        // Custom Category Chips
        folders.forEach { folder ->
            chipRow.addView(createChip(folder.name, selectedSfxPresetFolderId == folder.id, onClick = {
                selectedSfxPresetFolderId = folder.id
                dialog?.dismiss()
                showSfxPresetPickerDialog()
            }))
        }

        val filteredPresets = when (selectedSfxPresetFolderId) {
            "ALL" -> allPresets
            "UNASSIGNED" -> allPresets.filter { it.getSfxFolderIds().isEmpty() }
            else -> allPresets.filter { it.getSfxFolderIds().contains(selectedSfxPresetFolderId) }
        }

        val recyclerView = androidx.recyclerview.widget.RecyclerView(this).apply {
            layoutManager = androidx.recyclerview.widget.GridLayoutManager(this@EditorActivity, 3)
            setPadding(dpToPx(8), dpToPx(8), dpToPx(8), dpToPx(8))
            clipToPadding = false
        }

        val adapter = object : androidx.recyclerview.widget.RecyclerView.Adapter<androidx.recyclerview.widget.RecyclerView.ViewHolder>() {
            override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): androidx.recyclerview.widget.RecyclerView.ViewHolder {
                val frame = object : FrameLayout(this@EditorActivity) {
                    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                        super.onMeasure(widthMeasureSpec, widthMeasureSpec)
                    }
                }.apply {
                    layoutParams = androidx.recyclerview.widget.RecyclerView.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply {
                        setMargins(dpToPx(4), dpToPx(4), dpToPx(4), dpToPx(4))
                    }
                    background = GradientDrawable().apply {
                        setColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appCardBgColor))
                        setStroke(dpToPx(1), com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appCardBorderColor))
                        cornerRadius = dpToPx(8).toFloat()
                    }
                }
                val imageView = ImageView(this@EditorActivity).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT
                    ).apply {
                        gravity = Gravity.CENTER
                        setMargins(dpToPx(4), dpToPx(4), dpToPx(4), dpToPx(4))
                    }
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }
                frame.addView(imageView)
                return object : androidx.recyclerview.widget.RecyclerView.ViewHolder(frame) {}
            }

            val sfxPreviewCache = mutableMapOf<String, android.graphics.Bitmap>()

            override fun onBindViewHolder(holder: androidx.recyclerview.widget.RecyclerView.ViewHolder, position: Int) {
                val preset = filteredPresets[position]
                val frame = holder.itemView as FrameLayout
                val imageView = frame.getChildAt(0) as ImageView

                imageView.setImageBitmap(null)
                val thumbSize = dpToPx(100)
                val cacheKey = preset.id
                if (sfxPreviewCache.containsKey(cacheKey)) {
                    imageView.setImageBitmap(sfxPreviewCache[cacheKey])
                } else {
                    lifecycleScope.launch(Dispatchers.IO) {
                        val thumbnail = com.astral.typer.utils.SfxPresetManager.generateThumbnail(
                            this@EditorActivity,
                            preset,
                            thumbSize,
                            thumbSize
                        )
                        withContext(Dispatchers.Main) {
                            sfxPreviewCache[cacheKey] = thumbnail
                            if (holder.adapterPosition == position) {
                                imageView.setImageBitmap(thumbnail)
                            }
                        }
                    }
                }

                frame.setOnClickListener {
                    binding.saveSidebar.root.visibility = View.GONE

                    com.astral.typer.utils.UndoManager.saveState(canvasView.getLayers())
                    val newLayer = com.astral.typer.models.TextLayer(preset.text, Color.BLACK)
                    com.astral.typer.utils.SfxPresetManager.applyPresetToLayer(preset, newLayer, this@EditorActivity)

                    newLayer.x = canvasView.canvasWidth / 2f
                    newLayer.y = canvasView.canvasHeight / 2f

                    canvasView.getLayers().add(newLayer)
                    canvasView.selectLayer(newLayer)
                    canvasView.invalidate()

                    dialog?.dismiss()
                }
            }

            override fun getItemCount(): Int = filteredPresets.size
        }

        recyclerView.adapter = adapter
        mainLayout.addView(recyclerView)

        dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Insert SFX Preset")
            .setView(mainLayout)
            .setNegativeButton("Cancel", null)
            .create()

        dialog.show()
    }

    private fun convertTextToSmartShape(textLayer: TextLayer) {
        val baseSvgString = textLayer.generateSvgPathString()
        if (baseSvgString.isEmpty()) {
            Toast.makeText(this, "Gagal mengkonversi TextLayer ke Smart Shape!", Toast.LENGTH_SHORT).show()
            return
        }

        val layers = canvasView.getLayers()
        val index = layers.indexOf(textLayer)
        if (index < 0) return

        // Collect all clipped layers attached directly above this TextLayer
        val clippedLayers = mutableListOf<Layer>()
        var scan = index + 1
        while (scan < layers.size && layers[scan].isClipped) {
            clippedLayers.add(layers[scan])
            scan++
        }

        var finalSvgString = baseSvgString
        val visibleClipped = clippedLayers.filter { it.isVisible }
        if (visibleClipped.isNotEmpty()) {
            val w = textLayer.getWidth()
            val h = textLayer.getContentHeight()
            val pad = textLayer.calculatePadding()
            val svgW = (w + pad * 2f).coerceAtLeast(1f)
            val svgH = (h + pad * 2f).coerceAtLeast(1f)

            val maxDim = 2048f
            val scaleToBmp = minOf(1f, maxDim / maxOf(svgW, svgH)).coerceAtLeast(0.1f)
            val bmpW = (svgW * scaleToBmp).toInt().coerceAtLeast(1)
            val bmpH = (svgH * scaleToBmp).toInt().coerceAtLeast(1)

            val clippedBitmap = android.graphics.Bitmap.createBitmap(bmpW, bmpH, android.graphics.Bitmap.Config.ARGB_8888)
            try {
                val bmpCanvas = android.graphics.Canvas(clippedBitmap)
                bmpCanvas.scale(scaleToBmp, scaleToBmp)
                bmpCanvas.translate(svgW / 2f, svgH / 2f)

                // Map canvas-space clipped layers into TextLayer's local SVG viewBox space
                val invSx = if (kotlin.math.abs(textLayer.scaleX) > 1e-4f) 1f / textLayer.scaleX else 1f
                val invSy = if (kotlin.math.abs(textLayer.scaleY) > 1e-4f) 1f / textLayer.scaleY else 1f
                bmpCanvas.scale(invSx, invSy)
                bmpCanvas.rotate(-textLayer.rotation)
                bmpCanvas.translate(-textLayer.x, -textLayer.y)

                val hasNonNormalBlend = visibleClipped.any { it.blendMode != "NORMAL" }
                val saveCount = bmpCanvas.saveLayer(null, null)
                val prevMaskFlag = textLayer.isDrawingClippingMask
                try {
                    if (hasNonNormalBlend) {
                        textLayer.isDrawingClippingMask = false
                        textLayer.draw(bmpCanvas, false, 1.0f)
                    } else {
                        textLayer.isDrawingClippingMask = true
                        textLayer.draw(bmpCanvas, false, 1.0f)
                    }
                } finally {
                    textLayer.isDrawingClippingMask = prevMaskFlag
                }

                val clipPaint = android.graphics.Paint().apply {
                    xfermode = android.graphics.PorterDuffXfermode(
                        if (hasNonNormalBlend) android.graphics.PorterDuff.Mode.SRC_ATOP
                        else android.graphics.PorterDuff.Mode.SRC_IN
                    )
                }
                bmpCanvas.saveLayer(null, clipPaint)
                for (clipped in visibleClipped) {
                    clipped.draw(bmpCanvas, false, 1.0f)
                }
                bmpCanvas.restore()
                bmpCanvas.restoreToCount(saveCount)

                val baos = java.io.ByteArrayOutputStream()
                clippedBitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, baos)
                val base64Png = android.util.Base64.encodeToString(baos.toByteArray(), android.util.Base64.NO_WRAP)

                val svgWithXlink = if (finalSvgString.contains("xmlns:xlink=")) {
                    finalSvgString
                } else {
                    finalSvgString.replaceFirst(
                        "<svg ",
                        "<svg xmlns:xlink=\"http://www.w3.org/1999/xlink\" "
                    )
                }
                val imgTag = String.format(
                    java.util.Locale.US,
                    "  <image x=\"0\" y=\"0\" width=\"%.2f\" height=\"%.2f\" preserveAspectRatio=\"none\" xlink:href=\"data:image/png;base64,%s\" />\n",
                    svgW, svgH, base64Png
                )
                val closeIdx = svgWithXlink.lastIndexOf("</svg>")
                if (closeIdx >= 0) {
                    finalSvgString = svgWithXlink.substring(0, closeIdx) + imgTag + svgWithXlink.substring(closeIdx)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                if (!clippedBitmap.isRecycled) clippedBitmap.recycle()
            }
        }

        val shapeLayer = ShapeLayer(finalSvgString, textLayer.color).apply {
            isSmartShape = true
            customWidth = textLayer.getWidth()
            customHeight = textLayer.getContentHeight()

            // Common layer properties
            x = textLayer.x
            y = textLayer.y
            rotation = textLayer.rotation
            scaleX = textLayer.scaleX
            scaleY = textLayer.scaleY
            opacity = textLayer.opacity
            blendMode = textLayer.blendMode
            isVisible = textLayer.isVisible
            isLocked = textLayer.isLocked
            isClipped = textLayer.isClipped
            name = if (textLayer.name.isNotEmpty() && textLayer.name != "Text Layer") "${textLayer.name} (Shape)" else "Smart Shape"

            // Opacity Gradient
            isOpacityGradient = textLayer.isOpacityGradient
            opacityStart = textLayer.opacityStart
            opacityEnd = textLayer.opacityEnd
            opacityAngle = textLayer.opacityAngle

            // All text fills, gradients, strokes, textures, patterns, and warp/perspective are baked into the SVG vector document.
            // ShapeLayer's own layer strokes/gradients/transforms start reset/disabled
            // so the user can add new layer-level strokes (up to 3 additional levels, totaling 6 stroke levels) or new gradients.
            isGradient = false
            isGradientText = false
            isGradientStroke1 = false
            isGradientStroke2 = false
            isGradientStroke3 = false

            strokeWidth = 0f
            doubleStrokeWidth = 0f
            tripleStrokeWidth = 0f

            isPerspective = false
            perspectivePoints = null
            isWarp = false
            warpRows = 1
            warpCols = 1
            warpMesh = null

            // Erase
            if (textLayer.eraseMask != null) {
                eraseMask = textLayer.eraseMask!!.copy(textLayer.eraseMask!!.config, true)
            }
            for (p in textLayer.erasePaths) {
                erasePaths.add(com.astral.typer.models.ErasePathData(android.graphics.Path(p.path), p.size, p.opacity, p.hardness, p.points))
            }
        }

        com.astral.typer.utils.UndoManager.saveState(layers)
        layers[index] = shapeLayer
        if (clippedLayers.isNotEmpty()) {
            layers.removeAll(clippedLayers.toSet())
        }
        canvasView.selectLayer(shapeLayer)
        canvasView.invalidate()
        showPropertiesMenu()
        binding.saveSidebar.root.visibility = View.GONE
        val toastMsg = if (clippedLayers.isNotEmpty()) {
            "Converted to Smart Shape (merged ${clippedLayers.size} clipped ${if (clippedLayers.size == 1) "layer" else "layers"})"
        } else {
            "Converted to Smart Shape"
        }
        Toast.makeText(this, toastMsg, Toast.LENGTH_SHORT).show()
    }

    private fun addWatermarkLayer(isAuto: Boolean) {
        val watermarkFile = java.io.File(filesDir, "watermark.png")
        if (!watermarkFile.exists()) {
            if (!isAuto) Toast.makeText(this, "Watermark file not found. Please import it in Settings.", Toast.LENGTH_SHORT).show()
            return
        }

        try {
            val bitmap = android.graphics.BitmapFactory.decodeFile(watermarkFile.absolutePath)
            if (bitmap != null) {
                val settingsPrefs = getSharedPreferences("settings_prefs", MODE_PRIVATE)
                val opacity = settingsPrefs.getInt("watermark_opacity", 255)
                val position = if (isAuto) settingsPrefs.getString("watermark_position", "Center") ?: "Center" else "Center"
                val autoScaling = settingsPrefs.getBoolean("watermark_auto_scaling", false)

                val layer = ImageLayer(bitmap, null)
                layer.name = "Watermark"
                layer.opacity = opacity

                val cw = canvasView.canvasWidth
                val ch = canvasView.canvasHeight

                var scale = 1f
                if (autoScaling && bitmap.width > 0) {
                    val scaleFactorPercent = settingsPrefs.getInt("watermark_scale_factor", 25)
                    scale = (cw * (scaleFactorPercent / 100f)) / bitmap.width
                }
                layer.scaleX = scale
                layer.scaleY = scale

                val scaledW = (bitmap.width * scale).toInt()
                val scaledH = (bitmap.height * scale).toInt()

                val posPoint = calculateWatermarkPosition(position, cw, ch, scaledW, scaledH)
                layer.x = posPoint.x
                layer.y = posPoint.y

                canvasView.getLayers().add(layer)
                canvasView.invalidate()
                if (!isAuto) Toast.makeText(this, "Watermark Inserted", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun calculateWatermarkPosition(pos: String, canvasW: Int, canvasH: Int, layerW: Int, layerH: Int): android.graphics.PointF {
        val margin = 50f
        return when (pos) {
            "Upper left" -> android.graphics.PointF(margin + layerW / 2f, margin + layerH / 2f)
            "Top" -> android.graphics.PointF(canvasW / 2f, margin + layerH / 2f)
            "Upper Right" -> android.graphics.PointF(canvasW - margin - layerW / 2f, margin + layerH / 2f)
            "Middle Left" -> android.graphics.PointF(margin + layerW / 2f, canvasH / 2f)
            "Center" -> android.graphics.PointF(canvasW / 2f, canvasH / 2f)
            "Middle Right" -> android.graphics.PointF(canvasW - margin - layerW / 2f, canvasH / 2f)
            "Bottom Left" -> android.graphics.PointF(margin + layerW / 2f, canvasH - margin - layerH / 2f)
            "Bottom" -> android.graphics.PointF(canvasW / 2f, canvasH - margin - layerH / 2f)
            "Bottom Right" -> android.graphics.PointF(canvasW - margin - layerW / 2f, canvasH - margin - layerH / 2f)
            "Random" -> {
                val rx = (margin + layerW / 2f) + (Math.random() * (canvasW - 2 * margin - layerW)).toFloat()
                val ry = (margin + layerH / 2f) + (Math.random() * (canvasH - 2 * margin - layerH)).toFloat()
                android.graphics.PointF(rx, ry)
            }
            else -> android.graphics.PointF(canvasW / 2f, canvasH / 2f)
        }
    }

    private fun showOpacityMenu() {
        val container = prepareContainer()
        val layer = canvasView.getSelectedLayer() ?: return
        if (layer !is StylableLayer) return

        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(16,16,16,16) }

        // 1. Blend Mode
        val modes = arrayOf("NORMAL", "OVERLAY", "ADD", "MULTIPLY", "SCREEN", "DARKEN", "LIGHTEN")
        val spinner = android.widget.Spinner(this)
        val adapter = android.widget.ArrayAdapter(this, R.layout.item_spinner, modes)
        adapter.setDropDownViewResource(R.layout.item_spinner_dropdown)
        spinner.adapter = adapter

        // Set selection
        var currentIdx = 0
        for ((i, m) in modes.withIndex()) {
            if (m == layer.blendMode) currentIdx = i
        }
        spinner.setSelection(currentIdx)

        spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p0: android.widget.AdapterView<*>?, p1: View?, pos: Int, p3: Long) {
                layer.blendMode = modes[pos]
                canvasView.invalidate()
            }
            override fun onNothingSelected(p0: android.widget.AdapterView<*>?) {}
        }
        layout.addView(TextView(this).apply { text = "Blend Mode"; setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorSecondary)) })
        layout.addView(spinner)

        // 2. Global Opacity
        val s1 = createSlider("Opacity: ${(layer.opacity/2.55f).toInt()}%", layer.opacity, 255) {
            layer.opacity = it
            canvasView.invalidate()
        }
        val tv1 = s1.findViewWithTag<TextView>("SLIDER_LABEL")
        val sb1 = s1.findViewWithTag<SeekBar>("SLIDER_BAR")
        sb1?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                layer.opacity = p
                tv1?.text = "Opacity: ${(p/2.55f).toInt()}%"
                canvasView.invalidate()
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        layout.addView(s1)

        // 3. Gradient Opacity
        val toggleGrad = android.widget.CheckBox(this).apply {
            text = "Gradient Opacity"
            isChecked = layer.isOpacityGradient
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@EditorActivity, com.astral.typer.R.attr.appTextColorPrimary))
            buttonTintList = android.content.res.ColorStateList.valueOf(Color.CYAN)
            setOnCheckedChangeListener { _, b ->
                layer.isOpacityGradient = b
                canvasView.invalidate()
            }
        }
        layout.addView(toggleGrad)

        // Start Alpha
        val layerOpStart = layer.opacityStart
        val s2 = createSlider("Left Alpha: ${(layerOpStart/2.55f).toInt()}%", layerOpStart, 255) {
            layer.opacityStart = it
            canvasView.invalidate()
        }
        val tv2 = s2.findViewWithTag<TextView>("SLIDER_LABEL")
        val sb2 = s2.findViewWithTag<SeekBar>("SLIDER_BAR")
        sb2?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                layer.opacityStart = p
                tv2?.text = "Left Alpha: ${(p/2.55f).toInt()}%"
                canvasView.invalidate()
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        layout.addView(s2)

        // End Alpha
        val layerOpEnd = layer.opacityEnd
        val s3 = createSlider("Right Alpha: ${(layerOpEnd/2.55f).toInt()}%", layerOpEnd, 255) {
            layer.opacityEnd = it
            canvasView.invalidate()
        }
        val tv3 = s3.findViewWithTag<TextView>("SLIDER_LABEL")
        val sb3 = s3.findViewWithTag<SeekBar>("SLIDER_BAR")
        sb3?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                layer.opacityEnd = p
                tv3?.text = "Right Alpha: ${(p/2.55f).toInt()}%"
                canvasView.invalidate()
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        layout.addView(s3)

        // Angle
        val layerOpAngle = layer.opacityAngle
        val s4 = createSlider("Angle: ${layerOpAngle}°", layerOpAngle, 360) {
            layer.opacityAngle = it
            canvasView.invalidate()
        }
        val tv4 = s4.findViewWithTag<TextView>("SLIDER_LABEL")
        val sb4 = s4.findViewWithTag<SeekBar>("SLIDER_BAR")
        sb4?.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, b: Boolean) {
                layer.opacityAngle = p
                tv4?.text = "Angle: $p°"
                canvasView.invalidate()
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        layout.addView(s4)

        scroll.addView(layout)
        container.addView(scroll)
    }
}
