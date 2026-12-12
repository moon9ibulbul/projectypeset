package com.astral.typer

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import android.widget.Spinner
import android.widget.LinearLayout
import android.widget.ArrayAdapter
import android.widget.AdapterView
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.astral.typer.utils.LaMaProcessor
import com.astral.typer.utils.BubbleDetectorProcessor

class SettingsActivity : AppCompatActivity() {

    private lateinit var tvCacheSize: TextView
    private lateinit var btnClearCache: Button
    private lateinit var cbStyle: CheckBox
    private lateinit var cbFavorite: CheckBox
    private lateinit var cbMyFont: CheckBox
    private lateinit var cbWarpPreset: CheckBox
    private lateinit var cbSfxPreset: CheckBox
    private lateinit var cbAutosave: CheckBox

    // Watermark Views
    private lateinit var cbEnableWatermark: CheckBox
    private lateinit var layoutWatermarkOptions: android.widget.LinearLayout
    private lateinit var btnImportWatermark: Button
    private lateinit var btnDeleteWatermark: Button
    private lateinit var ivWatermarkPreview: android.widget.ImageView
    private lateinit var tvWatermarkOpacity: TextView
    private lateinit var sbWatermarkOpacity: android.widget.SeekBar
    private lateinit var cbAutoWatermark: CheckBox
    private lateinit var cbWatermarkAutoScaling: CheckBox
    private lateinit var layoutWatermarkScale: android.widget.LinearLayout
    private lateinit var tvWatermarkScale: TextView
    private lateinit var sbWatermarkScale: android.widget.SeekBar
    private lateinit var layoutWatermarkPosition: android.widget.LinearLayout
    private lateinit var spinnerWatermarkPosition: android.widget.Spinner

    private lateinit var tvPdfQuality: TextView
    private lateinit var sbPdfQuality: android.widget.SeekBar

    // Export Launcher
    private val exportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        uri?.let { performExport(it) }
    }

    // Import Launcher
    private val importLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { performImport(it) }
    }

    private val watermarkLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { handleWatermarkImport(it) }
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
        setContentView(R.layout.activity_settings)

        // Setup Expandable Sections
        setupExpandableSection(
            findViewById(R.id.headerAppearance),
            findViewById(R.id.contentAppearance),
            findViewById(R.id.ivAppearanceArrow)
        )
        setupExpandableSection(
            findViewById(R.id.headerDataFont),
            findViewById(R.id.contentDataFont),
            findViewById(R.id.ivDataFontArrow)
        )
        setupExpandableSection(
            findViewById(R.id.headerWatermark),
            findViewById(R.id.contentWatermark),
            findViewById(R.id.ivWatermarkArrow)
        )
        val headerAiModels = findViewById<android.view.View>(R.id.headerAiModels)
        val contentAiModels = findViewById<android.view.View>(R.id.contentAiModels)
        val ivAiModelsArrow = findViewById<ImageView>(R.id.ivAiModelsArrow)
        setupExpandableSection(headerAiModels, contentAiModels, ivAiModelsArrow)

        setupExpandableSection(
            findViewById(R.id.headerPdfExport),
            findViewById(R.id.contentPdfExport),
            findViewById(R.id.ivPdfExportArrow)
        )
        setupExpandableSection(
            findViewById(R.id.headerOther),
            findViewById(R.id.contentOther),
            findViewById(R.id.ivOtherArrow)
        )

        // Bind Views
        tvCacheSize = findViewById(R.id.tvCacheSize)
        btnClearCache = findViewById(R.id.btnClearCache)
        cbStyle = findViewById(R.id.cbStyle)
        cbFavorite = findViewById(R.id.cbFavorite)
        cbMyFont = findViewById(R.id.cbMyFont)
        cbWarpPreset = findViewById(R.id.cbWarpPreset)
        cbSfxPreset = findViewById(R.id.cbSfxPreset)
        cbAutosave = findViewById(R.id.cbAutosave)

        findViewById<Button>(R.id.btnSfxStudio).setOnClickListener {
            val intent = Intent(this, SfxStudioActivity::class.java)
            startActivity(intent)
        }

        val settingsPrefs = getSharedPreferences("settings_prefs", MODE_PRIVATE)
        cbAutosave.isChecked = settingsPrefs.getBoolean("enable_autosave", false)

        val layoutAutosaveInterval = findViewById<LinearLayout>(R.id.layoutAutosaveInterval)
        val spinnerAutosaveInterval = findViewById<Spinner>(R.id.spinnerAutosaveInterval)
        val intervalValues = intArrayOf(0, 15, 30, 60, 120, 180, 300, 600)
        val intervalLabels = arrayOf("Nonaktif", "15 Detik", "30 Detik", "1 Menit", "2 Menit", "3 Menit", "5 Menit", "10 Menit")

        val spinnerIconTint = android.content.res.ColorStateList.valueOf(
            com.astral.typer.utils.ThemeUtils.getColorFromAttr(this, R.attr.appIconTint)
        )
        val autosaveAdapter = ArrayAdapter(this, R.layout.item_spinner, intervalLabels)
        autosaveAdapter.setDropDownViewResource(R.layout.item_spinner_dropdown)
        spinnerAutosaveInterval.adapter = autosaveAdapter
        spinnerAutosaveInterval.backgroundTintList = spinnerIconTint

        val currentIntervalSeconds = if (settingsPrefs.contains("autosave_interval_seconds")) {
            settingsPrefs.getInt("autosave_interval_seconds", 0)
        } else {
            val legacyMinutes = settingsPrefs.getInt("autosave_interval_minutes", 0)
            val sec = legacyMinutes * 60
            settingsPrefs.edit().putInt("autosave_interval_seconds", sec).apply()
            sec
        }
        val initialSelection = intervalValues.indexOf(currentIntervalSeconds).let { if (it >= 0) it else 0 }
        spinnerAutosaveInterval.setSelection(initialSelection)

        layoutAutosaveInterval.visibility = if (cbAutosave.isChecked) View.VISIBLE else View.GONE

        cbAutosave.setOnCheckedChangeListener { _, isChecked ->
            settingsPrefs.edit().putBoolean("enable_autosave", isChecked).apply()
            layoutAutosaveInterval.visibility = if (isChecked) View.VISIBLE else View.GONE
        }

        spinnerAutosaveInterval.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val selectedSeconds = intervalValues[position]
                settingsPrefs.edit()
                    .putInt("autosave_interval_seconds", selectedSeconds)
                    .putInt("autosave_interval_minutes", selectedSeconds / 60)
                    .apply()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        val spinnerStyleGridColumns = findViewById<Spinner>(R.id.spinnerStyleGridColumns)
        val styleGridValues = intArrayOf(3, 4, 5)
        val styleGridAdapter = ArrayAdapter(this, R.layout.item_spinner, styleGridValues.map { "$it Columns" })
        styleGridAdapter.setDropDownViewResource(R.layout.item_spinner_dropdown)
        spinnerStyleGridColumns.adapter = styleGridAdapter
        spinnerStyleGridColumns.backgroundTintList = spinnerIconTint
        val savedStyleGrid = settingsPrefs.getInt("style_grid_columns", 3)
        spinnerStyleGridColumns.setSelection(styleGridValues.indexOf(savedStyleGrid).let { if (it >= 0) it else 0 })
        spinnerStyleGridColumns.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                settingsPrefs.edit().putInt("style_grid_columns", styleGridValues[position]).apply()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        val cbDisableSnap = findViewById<CheckBox>(R.id.cbDisableSnap)
        cbDisableSnap.isChecked = settingsPrefs.getBoolean("disable_snap_to_center", false)
        cbDisableSnap.setOnCheckedChangeListener { _, isChecked ->
            settingsPrefs.edit().putBoolean("disable_snap_to_center", isChecked).apply()
        }

        val cbDisableFastInteraction = findViewById<CheckBox>(R.id.cbDisableFastInteraction)
        cbDisableFastInteraction.isChecked = settingsPrefs.getBoolean("disable_fast_interaction", false)
        cbDisableFastInteraction.setOnCheckedChangeListener { _, isChecked ->
            settingsPrefs.edit().putBoolean("disable_fast_interaction", isChecked).apply()
        }

        val cbDisableLOD = findViewById<CheckBox>(R.id.cbDisableLOD)
        cbDisableLOD.isChecked = settingsPrefs.getBoolean("disable_lod_scaling", false)
        cbDisableLOD.setOnCheckedChangeListener { _, isChecked ->
            settingsPrefs.edit().putBoolean("disable_lod_scaling", isChecked).apply()
        }

        val cbDisableWarpPresetOption = findViewById<CheckBox>(R.id.cbDisableWarpPreset)
        cbDisableWarpPresetOption.isChecked = settingsPrefs.getBoolean("disable_warp_preset", false)
        cbDisableWarpPresetOption.setOnCheckedChangeListener { _, isChecked ->
            settingsPrefs.edit().putBoolean("disable_warp_preset", isChecked).apply()
        }

        val cbEraseCursorEnabled = findViewById<CheckBox>(R.id.cbEraseCursorEnabled)
        val layoutEraseCursorShape = findViewById<LinearLayout>(R.id.layoutEraseCursorShape)
        val spinnerEraseCursorShape = findViewById<Spinner>(R.id.spinnerEraseCursorShape)
        val eraseCursorShapeLabels = arrayOf("Lingkaran", "Crosshair")
        val eraseCursorShapeValues = arrayOf("CIRCLE", "CROSSHAIR")
        val eraseCursorShapeAdapter = ArrayAdapter(this, R.layout.item_spinner, eraseCursorShapeLabels)
        eraseCursorShapeAdapter.setDropDownViewResource(R.layout.item_spinner_dropdown)
        spinnerEraseCursorShape.adapter = eraseCursorShapeAdapter
        spinnerEraseCursorShape.backgroundTintList = spinnerIconTint

        val isEraseCursorOn = settingsPrefs.getBoolean("enable_erase_cursor", true)
        cbEraseCursorEnabled.isChecked = isEraseCursorOn
        layoutEraseCursorShape.visibility = if (isEraseCursorOn) View.VISIBLE else View.GONE

        val savedEraseCursorShape = settingsPrefs.getString("erase_cursor_shape", "CIRCLE") ?: "CIRCLE"
        spinnerEraseCursorShape.setSelection(eraseCursorShapeValues.indexOf(savedEraseCursorShape).coerceAtLeast(0))

        cbEraseCursorEnabled.setOnCheckedChangeListener { _, isChecked ->
            settingsPrefs.edit().putBoolean("enable_erase_cursor", isChecked).apply()
            layoutEraseCursorShape.visibility = if (isChecked) View.VISIBLE else View.GONE
        }

        spinnerEraseCursorShape.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                settingsPrefs.edit().putString("erase_cursor_shape", eraseCursorShapeValues[position]).apply()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        val tvBottomMenuHeight = findViewById<TextView>(R.id.tvBottomMenuHeight)
        val sbBottomMenuHeight = findViewById<android.widget.SeekBar>(R.id.sbBottomMenuHeight)

        val currentBottomMenuHeight = settingsPrefs.getInt("bottom_menu_height", 180)
        val progressBottomMenu = (currentBottomMenuHeight - 120).coerceIn(0, 280)
        sbBottomMenuHeight.progress = progressBottomMenu
        tvBottomMenuHeight.text = "Tinggi Popup Menu Bawah: ${currentBottomMenuHeight} dp"

        findViewById<android.view.View>(R.id.btnMinusBottomMenuHeight)?.setOnClickListener {
            if (sbBottomMenuHeight.progress > 0) sbBottomMenuHeight.progress -= 10
        }
        findViewById<android.view.View>(R.id.btnPlusBottomMenuHeight)?.setOnClickListener {
            if (sbBottomMenuHeight.progress < sbBottomMenuHeight.max) sbBottomMenuHeight.progress += 10
        }
        sbBottomMenuHeight.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                val actualHeight = progress + 120
                tvBottomMenuHeight.text = "Tinggi Popup Menu Bawah: ${actualHeight} dp"
                settingsPrefs.edit().putInt("bottom_menu_height", actualHeight).apply()
            }
            override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) {}
        })


        findViewById<Button>(R.id.btnReorderBottomMenu).setOnClickListener {
            showTextMenuOrderDialog()
        }

        // Watermark Logic
        cbEnableWatermark = findViewById(R.id.cbEnableWatermark)
        layoutWatermarkOptions = findViewById(R.id.layoutWatermarkOptions)
        btnImportWatermark = findViewById(R.id.btnImportWatermark)
        btnDeleteWatermark = findViewById(R.id.btnDeleteWatermark)
        ivWatermarkPreview = findViewById(R.id.ivWatermarkPreview)
        tvWatermarkOpacity = findViewById(R.id.tvWatermarkOpacity)
        sbWatermarkOpacity = findViewById(R.id.sbWatermarkOpacity)
        cbAutoWatermark = findViewById(R.id.cbAutoWatermark)
        layoutWatermarkPosition = findViewById(R.id.layoutWatermarkPosition)
        spinnerWatermarkPosition = findViewById(R.id.spinnerWatermarkPosition)

        val isWatermarkEnabled = settingsPrefs.getBoolean("enable_watermark", false)
        cbEnableWatermark.isChecked = isWatermarkEnabled
        layoutWatermarkOptions.visibility = if (isWatermarkEnabled) android.view.View.VISIBLE else android.view.View.GONE

        cbEnableWatermark.setOnCheckedChangeListener { _, isChecked ->
            settingsPrefs.edit().putBoolean("enable_watermark", isChecked).apply()
            layoutWatermarkOptions.visibility = if (isChecked) android.view.View.VISIBLE else android.view.View.GONE
        }

        val watermarkOpacity = settingsPrefs.getInt("watermark_opacity", 255)
        sbWatermarkOpacity.progress = watermarkOpacity
        tvWatermarkOpacity.text = "Watermark Opacity: ${(watermarkOpacity / 2.55f).toInt()}%"

        findViewById<android.view.View>(R.id.btnMinusWatermarkOpacity)?.setOnClickListener {
            if (sbWatermarkOpacity.progress > 0) sbWatermarkOpacity.progress -= 1
        }
        findViewById<android.view.View>(R.id.btnPlusWatermarkOpacity)?.setOnClickListener {
            if (sbWatermarkOpacity.progress < sbWatermarkOpacity.max) sbWatermarkOpacity.progress += 1
        }
        sbWatermarkOpacity.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                tvWatermarkOpacity.text = "Watermark Opacity: ${(progress / 2.55f).toInt()}%"
                settingsPrefs.edit().putInt("watermark_opacity", progress).apply()
            }
            override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) {}
        })

        val isAutoWatermark = settingsPrefs.getBoolean("auto_watermark", false)
        cbAutoWatermark.isChecked = isAutoWatermark
        layoutWatermarkPosition.visibility = if (isAutoWatermark) android.view.View.VISIBLE else android.view.View.GONE

        cbAutoWatermark.setOnCheckedChangeListener { _, isChecked ->
            settingsPrefs.edit().putBoolean("auto_watermark", isChecked).apply()
            layoutWatermarkPosition.visibility = if (isChecked) android.view.View.VISIBLE else android.view.View.GONE
        }

        cbWatermarkAutoScaling = findViewById(R.id.cbWatermarkAutoScaling)
        layoutWatermarkScale = findViewById(R.id.layoutWatermarkScale)
        tvWatermarkScale = findViewById(R.id.tvWatermarkScale)
        sbWatermarkScale = findViewById(R.id.sbWatermarkScale)

        val isWatermarkAutoScaling = settingsPrefs.getBoolean("watermark_auto_scaling", false)
        cbWatermarkAutoScaling.isChecked = isWatermarkAutoScaling
        layoutWatermarkScale.visibility = if (isWatermarkAutoScaling) android.view.View.VISIBLE else android.view.View.GONE

        cbWatermarkAutoScaling.setOnCheckedChangeListener { _, isChecked ->
            settingsPrefs.edit().putBoolean("watermark_auto_scaling", isChecked).apply()
            layoutWatermarkScale.visibility = if (isChecked) android.view.View.VISIBLE else android.view.View.GONE
        }

        val watermarkScaleFactor = settingsPrefs.getInt("watermark_scale_factor", 25)
        sbWatermarkScale.progress = watermarkScaleFactor
        tvWatermarkScale.text = "Watermark Scale Factor: ${watermarkScaleFactor}%"

        findViewById<android.view.View>(R.id.btnMinusWatermarkScale)?.setOnClickListener {
            if (sbWatermarkScale.progress > 0) sbWatermarkScale.progress -= 1
        }
        findViewById<android.view.View>(R.id.btnPlusWatermarkScale)?.setOnClickListener {
            if (sbWatermarkScale.progress < sbWatermarkScale.max) sbWatermarkScale.progress += 1
        }
        sbWatermarkScale.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                val clampedProgress = progress.coerceAtLeast(1)
                tvWatermarkScale.text = "Watermark Scale Factor: ${clampedProgress}%"
                settingsPrefs.edit().putInt("watermark_scale_factor", clampedProgress).apply()
            }
            override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) {}
        })

        // Spinner Setup
        val positions = arrayOf("Upper left", "Top", "Upper Right", "Middle Left", "Center", "Middle Right", "Bottom Left", "Bottom", "Bottom Right", "Random")
        val adapter = android.widget.ArrayAdapter(this, R.layout.item_spinner, positions)
        adapter.setDropDownViewResource(R.layout.item_spinner_dropdown)
        spinnerWatermarkPosition.adapter = adapter

        val savedPosition = settingsPrefs.getString("watermark_position", "Center")
        val posIndex = positions.indexOf(savedPosition).coerceAtLeast(0)
        spinnerWatermarkPosition.setSelection(posIndex)

        spinnerWatermarkPosition.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                settingsPrefs.edit().putString("watermark_position", positions[position]).apply()
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }

        btnImportWatermark.setOnClickListener {
            watermarkLauncher.launch("image/*")
        }

        btnDeleteWatermark.setOnClickListener {
            val watermarkFile = File(filesDir, "watermark.png")
            if (watermarkFile.exists()) {
                watermarkFile.delete()
                updateWatermarkPreview()
                Toast.makeText(this, "Watermark deleted", Toast.LENGTH_SHORT).show()
            }
        }

        updateWatermarkPreview()

        // PDF Quality Logic
        tvPdfQuality = findViewById(R.id.tvPdfQuality)
        sbPdfQuality = findViewById(R.id.sbPdfQuality)

        val pdfQuality = settingsPrefs.getInt("pdf_quality", 90)
        sbPdfQuality.progress = pdfQuality
        tvPdfQuality.text = getString(R.string.pdf_quality, pdfQuality)

        findViewById<android.view.View>(R.id.btnMinusPdfQuality)?.setOnClickListener {
            if (sbPdfQuality.progress > 0) sbPdfQuality.progress -= 1
        }
        findViewById<android.view.View>(R.id.btnPlusPdfQuality)?.setOnClickListener {
            if (sbPdfQuality.progress < sbPdfQuality.max) sbPdfQuality.progress += 1
        }
        sbPdfQuality.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                tvPdfQuality.text = getString(R.string.pdf_quality, progress)
                settingsPrefs.edit().putInt("pdf_quality", progress).apply()
            }
            override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) {}
        })

        val btnExport = findViewById<Button>(R.id.btnExport)
        val btnImport = findViewById<Button>(R.id.btnImport)
        val btnDonate = findViewById<Button>(R.id.btnDonate)

        // Model Views (LaMa)
        val tvModelStatus = findViewById<TextView>(R.id.tvModelStatus)
        val pbModelDownload = findViewById<android.widget.ProgressBar>(R.id.pbModelDownload)
        val btnDownloadModel = findViewById<Button>(R.id.btnDownloadModel)
        val btnDeleteModel = findViewById<Button>(R.id.btnDeleteModel)

        // Model Views (Bubble Detector)
        val tvTyperModelStatus = findViewById<TextView>(R.id.tvTyperModelStatus)
        val pbTyperModelDownload = findViewById<android.widget.ProgressBar>(R.id.pbTyperModelDownload)
        val btnDownloadTyperModel = findViewById<Button>(R.id.btnDownloadTyperModel)
        val btnDeleteTyperModel = findViewById<Button>(R.id.btnDeleteTyperModel)

        // Model Views (Bubble Detector Int8)
        val tvTyperInt8ModelStatus = findViewById<TextView>(R.id.tvTyperInt8ModelStatus)
        val pbTyperInt8ModelDownload = findViewById<android.widget.ProgressBar>(R.id.pbTyperInt8ModelDownload)
        val btnDownloadTyperInt8Model = findViewById<Button>(R.id.btnDownloadTyperInt8Model)
        val btnDeleteTyperInt8Model = findViewById<Button>(R.id.btnDeleteTyperInt8Model)

        val layoutTyperModelSelect = findViewById<android.widget.LinearLayout>(R.id.layoutTyperModelSelect)
        val spinnerTyperModelSelect = findViewById<android.widget.Spinner>(R.id.spinnerTyperModelSelect)

        val cbInpaintDetectTextInside = findViewById<android.widget.CheckBox>(R.id.cbInpaintDetectTextInside)
        val cbInpaintDetectTextOutside = findViewById<android.widget.CheckBox>(R.id.cbInpaintDetectTextOutside)
        val cbFlattenInpaintMask = findViewById<android.widget.CheckBox>(R.id.cbFlattenInpaintMask)
        val rgInpaintDetectButtonAction = findViewById<android.widget.RadioGroup>(R.id.rgInpaintDetectButtonAction)
        val rbDetectAndInpaint = findViewById<android.widget.RadioButton>(R.id.rbDetectAndInpaint)
        val rbDetectOnly = findViewById<android.widget.RadioButton>(R.id.rbDetectOnly)
        val sbInpaintMaskPadding = findViewById<android.widget.SeekBar>(R.id.sbInpaintMaskPadding)
        val tvInpaintMaskPadding = findViewById<TextView>(R.id.tvInpaintMaskPadding)

        // Setup Inpaint UI State
        cbInpaintDetectTextInside.isChecked = settingsPrefs.getBoolean("inpaint_detect_text_inside", true)
        cbInpaintDetectTextOutside.isChecked = settingsPrefs.getBoolean("inpaint_detect_text_outside", false)
        cbFlattenInpaintMask.isChecked = settingsPrefs.getBoolean("inpaint_flatten_mask", false)

        val savedDetectAction = settingsPrefs.getString("inpaint_detect_button_action", "Detect + Inpaint")
        if (savedDetectAction == "Detect Only") {
            rbDetectOnly.isChecked = true
        } else {
            rbDetectAndInpaint.isChecked = true
        }

        // Setup Padding SeekBar (Range -20 to 20, represented as 0 to 40)
        val savedPadding = settingsPrefs.getInt("inpaint_text_padding", 2)
        val progressVal = savedPadding + 20
        sbInpaintMaskPadding.progress = progressVal.coerceIn(0, 40)
        tvInpaintMaskPadding.text = "Mask Padding: ${savedPadding}px"

        cbInpaintDetectTextInside.setOnCheckedChangeListener { _, isChecked ->
            settingsPrefs.edit().putBoolean("inpaint_detect_text_inside", isChecked).apply()
        }

        cbInpaintDetectTextOutside.setOnCheckedChangeListener { _, isChecked ->
            settingsPrefs.edit().putBoolean("inpaint_detect_text_outside", isChecked).apply()
        }

        cbFlattenInpaintMask.setOnCheckedChangeListener { _, isChecked ->
            settingsPrefs.edit().putBoolean("inpaint_flatten_mask", isChecked).apply()
        }

        rgInpaintDetectButtonAction.setOnCheckedChangeListener { _, checkedId ->
            val action = if (checkedId == R.id.rbDetectOnly) "Detect Only" else "Detect + Inpaint"
            settingsPrefs.edit().putString("inpaint_detect_button_action", action).apply()
        }

        findViewById<android.view.View>(R.id.btnMinusInpaintPadding)?.setOnClickListener {
            if (sbInpaintMaskPadding.progress > 0) sbInpaintMaskPadding.progress -= 1
        }
        findViewById<android.view.View>(R.id.btnPlusInpaintPadding)?.setOnClickListener {
            if (sbInpaintMaskPadding.progress < sbInpaintMaskPadding.max) sbInpaintMaskPadding.progress += 1
        }
        sbInpaintMaskPadding.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                val actualPadding = progress - 20
                tvInpaintMaskPadding.text = "Mask Padding: ${actualPadding}px"
                settingsPrefs.edit().putInt("inpaint_text_padding", actualPadding).apply()
            }
            override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) {}
        })


        // 3rd-party AI inpainting providers: opt-in checkbox + credentials
        setupAiProvider(
            enabledId = R.id.cbWavespeedEnabled,
            fieldsId = R.id.layoutWavespeedFields,
            apiKeyId = R.id.etWaveSpeedApiKey,
            modelId = R.id.etWaveSpeedModel,
            provider = com.astral.typer.utils.AiInpaintProvider.WAVESPEED
        )
        setupAiProvider(
            enabledId = R.id.cbFalEnabled,
            fieldsId = R.id.layoutFalFields,
            apiKeyId = R.id.etFalApiKey,
            modelId = R.id.etFalModel,
            provider = com.astral.typer.utils.AiInpaintProvider.FAL
        )
        setupAiProvider(
            enabledId = R.id.cbAgnesEnabled,
            fieldsId = R.id.layoutAgnesFields,
            apiKeyId = R.id.etAgnesApiKey,
            modelId = R.id.etAgnesModel,
            provider = com.astral.typer.utils.AiInpaintProvider.AGNES
        )

        setupAiProvider(
            enabledId = R.id.cbRunwareEnabled,
            fieldsId = R.id.layoutRunwareFields,
            apiKeyId = R.id.etRunwareApiKey,
            modelId = R.id.etRunwareModel,
            provider = com.astral.typer.utils.AiInpaintProvider.RUNWARE
        )

        setupAiProvider(
            enabledId = R.id.cbPollinationsEnabled,
            fieldsId = R.id.layoutPollinationsFields,
            apiKeyId = R.id.etPollinationsApiKey,
            modelId = R.id.etPollinationsModel,
            provider = com.astral.typer.utils.AiInpaintProvider.POLLINATIONS
        )

        setupAutoTranslateSettings(settingsPrefs)

        // Init LaMa Processor Logic
        val lamaProcessor = LaMaProcessor(this)
        // Init Bubble Processor
        val bubbleProcessor = BubbleDetectorProcessor(this)

        // Setup Spinner Options
        val modelVersions = arrayOf("Original", "Int8")
        val spinnerAdapter = android.widget.ArrayAdapter(this, R.layout.item_spinner, modelVersions)
        spinnerAdapter.setDropDownViewResource(R.layout.item_spinner_dropdown)
        spinnerTyperModelSelect.adapter = spinnerAdapter

        val savedModelVersion = settingsPrefs.getString("typer_model_version", "Int8")
        val modelIndex = modelVersions.indexOf(savedModelVersion).coerceAtLeast(0)
        spinnerTyperModelSelect.setSelection(modelIndex)

        spinnerTyperModelSelect.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                settingsPrefs.edit().putString("typer_model_version", modelVersions[position]).apply()
                bubbleProcessor.closeSession()
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }

        fun updateModelStatus() {
            if (lamaProcessor.isOriginalModelAvailable()) {
                tvModelStatus.text = "Status: Downloaded (Ready)"
                btnDownloadModel.text = "Redownload"
                btnDeleteModel.visibility = android.view.View.VISIBLE
            } else {
                tvModelStatus.text = "Status: Not Downloaded"
                btnDownloadModel.text = "Download Model (~200MB)"
                btnDeleteModel.visibility = android.view.View.GONE
            }

            if (bubbleProcessor.isOriginalModelAvailable()) {
                tvTyperModelStatus.text = "Status: Downloaded (Ready)"
                btnDownloadTyperModel.text = "Redownload"
                btnDeleteTyperModel.visibility = android.view.View.VISIBLE
            } else {
                tvTyperModelStatus.text = "Status: Not Downloaded"
                btnDownloadTyperModel.text = "Download Model (170 MB)"
                btnDeleteTyperModel.visibility = android.view.View.GONE
            }

            if (bubbleProcessor.isInt8ModelAvailable()) {
                tvTyperInt8ModelStatus.text = "Status: Downloaded (Ready)"
                btnDownloadTyperInt8Model.text = "Redownload"
                btnDeleteTyperInt8Model.visibility = android.view.View.VISIBLE
            } else {
                tvTyperInt8ModelStatus.text = "Status: Not Downloaded"
                btnDownloadTyperInt8Model.text = "Download Int8 Model (11 MB)"
                btnDeleteTyperInt8Model.visibility = android.view.View.GONE
            }

            if (bubbleProcessor.isOriginalModelAvailable() && bubbleProcessor.isInt8ModelAvailable()) {
                layoutTyperModelSelect.visibility = android.view.View.VISIBLE
            } else {
                layoutTyperModelSelect.visibility = android.view.View.GONE
            }
        }

        // Start collecting flows from ModelDownloadManager
        lifecycleScope.launch {
            com.astral.typer.utils.ModelDownloadManager.lamaState.collect { state ->
                when (state.status) {
                    com.astral.typer.utils.DownloadStatus.IDLE -> {
                        updateModelStatus()
                        pbModelDownload.visibility = android.view.View.GONE
                        btnDownloadModel.isEnabled = true
                    }
                    com.astral.typer.utils.DownloadStatus.DOWNLOADING -> {
                        btnDownloadModel.isEnabled = false
                        pbModelDownload.visibility = android.view.View.VISIBLE
                        pbModelDownload.progress = (state.progress * 100).toInt()
                        tvModelStatus.text = "Status: Downloading ${(state.progress * 100).toInt()}%"
                    }
                    com.astral.typer.utils.DownloadStatus.SUCCESS -> {
                        updateModelStatus()
                        pbModelDownload.visibility = android.view.View.GONE
                        btnDownloadModel.isEnabled = true
                    }
                    com.astral.typer.utils.DownloadStatus.FAILED -> {
                        tvModelStatus.text = "Status: Download Failed"
                        pbModelDownload.visibility = android.view.View.GONE
                        btnDownloadModel.isEnabled = true
                    }
                }
            }
        }

        lifecycleScope.launch {
            com.astral.typer.utils.ModelDownloadManager.bubbleState.collect { state ->
                when (state.status) {
                    com.astral.typer.utils.DownloadStatus.IDLE -> {
                        updateModelStatus()
                        pbTyperModelDownload.visibility = android.view.View.GONE
                        btnDownloadTyperModel.isEnabled = true
                    }
                    com.astral.typer.utils.DownloadStatus.DOWNLOADING -> {
                        btnDownloadTyperModel.isEnabled = false
                        pbTyperModelDownload.visibility = android.view.View.VISIBLE
                        pbTyperModelDownload.progress = (state.progress * 100).toInt()
                        tvTyperModelStatus.text = "Status: Downloading ${(state.progress * 100).toInt()}%"
                    }
                    com.astral.typer.utils.DownloadStatus.SUCCESS -> {
                        updateModelStatus()
                        pbTyperModelDownload.visibility = android.view.View.GONE
                        btnDownloadTyperModel.isEnabled = true
                    }
                    com.astral.typer.utils.DownloadStatus.FAILED -> {
                        tvTyperModelStatus.text = "Status: Download Failed"
                        pbTyperModelDownload.visibility = android.view.View.GONE
                        btnDownloadTyperModel.isEnabled = true
                    }
                }
            }
        }

        lifecycleScope.launch {
            com.astral.typer.utils.ModelDownloadManager.bubbleInt8State.collect { state ->
                when (state.status) {
                    com.astral.typer.utils.DownloadStatus.IDLE -> {
                        updateModelStatus()
                        pbTyperInt8ModelDownload.visibility = android.view.View.GONE
                        btnDownloadTyperInt8Model.isEnabled = true
                    }
                    com.astral.typer.utils.DownloadStatus.DOWNLOADING -> {
                        btnDownloadTyperInt8Model.isEnabled = false
                        pbTyperInt8ModelDownload.visibility = android.view.View.VISIBLE
                        pbTyperInt8ModelDownload.progress = (state.progress * 100).toInt()
                        tvTyperInt8ModelStatus.text = "Status: Downloading ${(state.progress * 100).toInt()}%"
                    }
                    com.astral.typer.utils.DownloadStatus.SUCCESS -> {
                        updateModelStatus()
                        pbTyperInt8ModelDownload.visibility = android.view.View.GONE
                        btnDownloadTyperInt8Model.isEnabled = true
                    }
                    com.astral.typer.utils.DownloadStatus.FAILED -> {
                        tvTyperInt8ModelStatus.text = "Status: Download Failed"
                        pbTyperInt8ModelDownload.visibility = android.view.View.GONE
                        btnDownloadTyperInt8Model.isEnabled = true
                    }
                }
            }
        }

        btnDownloadModel.setOnClickListener {
            com.astral.typer.utils.ModelDownloadManager.startLamaDownload(this@SettingsActivity)
        }

        btnDeleteModel.setOnClickListener {
            if (lamaProcessor.deleteModel()) {
                Toast.makeText(this, "Model LaMa deleted", Toast.LENGTH_SHORT).show()
            }
            updateModelStatus()
        }

        btnDownloadTyperModel.setOnClickListener {
            com.astral.typer.utils.ModelDownloadManager.startBubbleDownload(this@SettingsActivity)
        }

        btnDeleteTyperModel.setOnClickListener {
            if (bubbleProcessor.deleteOriginalModel()) {
                Toast.makeText(this, "Detector Original Model deleted", Toast.LENGTH_SHORT).show()
            }
            updateModelStatus()
        }

        btnDownloadTyperInt8Model.setOnClickListener {
            com.astral.typer.utils.ModelDownloadManager.startBubbleInt8Download(this@SettingsActivity)
        }

        btnDeleteTyperInt8Model.setOnClickListener {
            if (bubbleProcessor.deleteInt8Model()) {
                Toast.makeText(this, "Detector Int8 Model deleted", Toast.LENGTH_SHORT).show()
            }
            updateModelStatus()
        }

        // Handle auto-download from intent extra
        if (intent.getBooleanExtra("AUTO_DOWNLOAD", false)) {
            contentAiModels.visibility = android.view.View.VISIBLE
            ivAiModelsArrow.rotation = 180f
            com.astral.typer.utils.ModelDownloadManager.startLamaDownload(this@SettingsActivity)
            com.astral.typer.utils.ModelDownloadManager.startBubbleDownload(this@SettingsActivity)
        }


        // Theme Logic
        findViewById<Button>(R.id.btnChangeTheme).setOnClickListener {
            val dialogView = layoutInflater.inflate(R.layout.dialog_theme_picker, null)
            val dialog = android.app.AlertDialog.Builder(this)
                .setView(dialogView)
                .create()

            val rgThemes = dialogView.findViewById<android.widget.RadioGroup>(R.id.rgThemes)
            val appPrefs = getSharedPreferences("app_prefs", MODE_PRIVATE)
            val currentTheme = appPrefs.getString("app_theme", "Light Grey")

            when (currentTheme) {
                "Dark Grey" -> dialogView.findViewById<android.widget.RadioButton>(R.id.rbThemeDarkGrey).isChecked = true
                "Pitch Black" -> dialogView.findViewById<android.widget.RadioButton>(R.id.rbThemePitchBlack).isChecked = true
                "Light Grey" -> dialogView.findViewById<android.widget.RadioButton>(R.id.rbThemeLightGrey).isChecked = true
                "Light" -> dialogView.findViewById<android.widget.RadioButton>(R.id.rbThemeLight).isChecked = true
                "Cream" -> dialogView.findViewById<android.widget.RadioButton>(R.id.rbThemeCream).isChecked = true
                "Sunset" -> dialogView.findViewById<android.widget.RadioButton>(R.id.rbThemeSunset).isChecked = true
                "Pink" -> dialogView.findViewById<android.widget.RadioButton>(R.id.rbThemePink).isChecked = true
                else -> dialogView.findViewById<android.widget.RadioButton>(R.id.rbThemeLightGrey).isChecked = true
            }

            dialogView.findViewById<Button>(R.id.btnCancelTheme).setOnClickListener {
                dialog.dismiss()
            }

            dialogView.findViewById<Button>(R.id.btnApplyTheme).setOnClickListener {
                val selectedId = rgThemes.checkedRadioButtonId
                val newTheme = when (selectedId) {
                    R.id.rbThemeDarkGrey -> "Dark Grey"
                    R.id.rbThemePitchBlack -> "Pitch Black"
                    R.id.rbThemeLightGrey -> "Light Grey"
                    R.id.rbThemeLight -> "Light"
                    R.id.rbThemeCream -> "Cream"
                    R.id.rbThemeSunset -> "Sunset"
                    R.id.rbThemePink -> "Pink"
                    else -> "Light Grey"
                }

                appPrefs.edit().putString("app_theme", newTheme).apply()
                dialog.dismiss()

                finish()
            }

            dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
            dialog.show()
        }

        // Cache Logic
        updateCacheSize()
        btnClearCache.setOnClickListener {
            clearCache()
        }

        // Data Logic
        btnExport.setOnClickListener {
            if (!cbStyle.isChecked && !cbFavorite.isChecked && !cbMyFont.isChecked && !cbWarpPreset.isChecked && !cbSfxPreset.isChecked) {
                Toast.makeText(this, "Select at least one item to export", Toast.LENGTH_SHORT).show()
            } else {
                exportLauncher.launch("AstralTyper_Backup.zip")
            }
        }

        btnImport.setOnClickListener {
            importLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
        }

        findViewById<Button>(R.id.btnFontManager).setOnClickListener {
            val intent = Intent(this, FontActivity::class.java)
            intent?.let { startActivity(it) }
        }

        // Donate
        btnDonate.setOnClickListener {
            try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://parlor.astralscans.site/donasi.html"))
                intent?.let { startActivity(it) }
            } catch (e: Exception) {
                Toast.makeText(this, "Could not open browser", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val expandableSections = mutableListOf<Triple<android.view.View, android.view.View, ImageView>>()

    private fun setupExpandableSection(
        header: android.view.View,
        content: android.view.View,
        arrow: ImageView
    ) {
        val entry = Triple(header, content, arrow)
        if (!expandableSections.contains(entry)) {
            expandableSections.add(entry)
        }
        header.setOnClickListener {
            val parent = header.parent as? android.view.ViewGroup ?: content.parent as? android.view.ViewGroup
            parent?.let {
                android.transition.TransitionManager.beginDelayedTransition(it, android.transition.AutoTransition().apply {
                    duration = 200
                })
            }
            val isExpanded = content.visibility == android.view.View.VISIBLE
            if (isExpanded) {
                content.visibility = android.view.View.GONE
                arrow.animate().rotation(0f).setDuration(200).start()
            } else {
                for ((_, otherContent, otherArrow) in expandableSections) {
                    if (otherContent != content && otherContent.visibility == android.view.View.VISIBLE) {
                        otherContent.visibility = android.view.View.GONE
                        otherArrow.animate().rotation(0f).setDuration(200).start()
                    }
                }
                content.visibility = android.view.View.VISIBLE
                arrow.animate().rotation(180f).setDuration(200).start()
            }
        }
    }

    private fun updateCacheSize() {
        val sizeBytes = calculateSize(cacheDir)
        val sizeMb = sizeBytes / (1024.0 * 1024.0)
        tvCacheSize.text = String.format("Cache Size: %.2f MB", sizeMb)
    }

    private fun handleWatermarkImport(uri: Uri) {
        try {
            contentResolver.openInputStream(uri)?.use { input ->
                val watermarkFile = File(filesDir, "watermark.png")
                FileOutputStream(watermarkFile).use { output ->
                    input.copyTo(output)
                }
            }
            updateWatermarkPreview()
            Toast.makeText(this, "Watermark Imported", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(this, "Failed to import watermark", Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateWatermarkPreview() {
        val watermarkFile = File(filesDir, "watermark.png")
        if (watermarkFile.exists()) {
            ivWatermarkPreview.visibility = android.view.View.VISIBLE
            btnDeleteWatermark.visibility = android.view.View.VISIBLE
            val bitmap = android.graphics.BitmapFactory.decodeFile(watermarkFile.absolutePath)
            ivWatermarkPreview.setImageBitmap(bitmap)
        } else {
            ivWatermarkPreview.visibility = android.view.View.GONE
            btnDeleteWatermark.visibility = android.view.View.GONE
        }
    }

    private fun calculateSize(dir: File): Long {
        if (!dir.exists()) return 0
        var result: Long = 0
        dir.listFiles()?.forEach {
            result += if (it.isDirectory) calculateSize(it) else it.length()
        }
        return result
    }

    private fun clearCache() {
        try {
            if (cacheDir.exists()) {
                cacheDir.deleteRecursively()
            }
            Toast.makeText(this, "Cache Cleared", Toast.LENGTH_SHORT).show()
            updateCacheSize()
        } catch (e: Exception) {
            Toast.makeText(this, "Failed to clear cache", Toast.LENGTH_SHORT).show()
        }
    }

    private fun performExport(uri: Uri) {
        val dialogView = layoutInflater.inflate(R.layout.dialog_import_loading, null)
        val tvStatus = dialogView.findViewById<TextView>(R.id.tvImportStatus)
        val progressBar = dialogView.findViewById<android.widget.ProgressBar>(R.id.importProgressBar)
        tvStatus.text = "Exporting data..."
        progressBar.isIndeterminate = true

        val dialog = android.app.AlertDialog.Builder(this)
            .setView(dialogView)
            .setCancelable(false)
            .create()

        dialog.show()

        lifecycleScope.launch(Dispatchers.IO) {
            var isSuccess = false
            var errorMessage: String? = null
            try {
                val tempFile = File(cacheDir, "temp_export.zip")
                if (tempFile.exists()) tempFile.delete()

                ZipOutputStream(FileOutputStream(tempFile)).use { zipOut ->
                    // 1. Styles (SharedPrefs)
                    if (cbStyle.isChecked) {
                        addFileToZip(File(dataDir, "shared_prefs/style_prefs.xml"), "shared_prefs/style_prefs.xml", zipOut)
                    }

                    // 2. Favorites (SharedPrefs)
                    if (cbFavorite.isChecked) {
                        addFileToZip(File(dataDir, "shared_prefs/font_prefs.xml"), "shared_prefs/font_prefs.xml", zipOut)
                    }

                    // 3. My Fonts (Files)
                    if (cbMyFont.isChecked) {
                        val fontDir = File(filesDir, "fonts")
                        if (fontDir.exists()) {
                            fontDir.listFiles()?.forEach { file ->
                                addFileToZip(file, "files/fonts/${file.name}", zipOut)
                            }
                        }
                    }

                    // 4. Custom Warp Presets (SharedPrefs)
                    if (cbWarpPreset.isChecked) {
                        addFileToZip(File(dataDir, "shared_prefs/warp_preset_prefs.xml"), "shared_prefs/warp_preset_prefs.xml", zipOut)
                    }

                    // 5. Custom SFX Presets (SharedPrefs)
                    if (cbSfxPreset.isChecked) {
                        addFileToZip(File(dataDir, "shared_prefs/sfx_preset_prefs.xml"), "shared_prefs/sfx_preset_prefs.xml", zipOut)
                    }
                }

                // Write temp file to Uri
                contentResolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(tempFile).copyTo(out)
                }
                tempFile.delete()
                isSuccess = true
            } catch (e: Exception) {
                e.printStackTrace()
                errorMessage = e.message
            }

            withContext(Dispatchers.Main) {
                dialog.dismiss()
                if (isSuccess) {
                    Toast.makeText(this@SettingsActivity, "Export Successful", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this@SettingsActivity, "Export Failed: ${errorMessage ?: ""}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun addFileToZip(file: File, entryName: String, zipOut: ZipOutputStream) {
        if (!file.exists()) return
        FileInputStream(file).use { fis ->
            zipOut.putNextEntry(ZipEntry(entryName))
            fis.copyTo(zipOut)
            zipOut.closeEntry()
        }
    }

    private fun performImport(uri: Uri) {
        val dialogView = layoutInflater.inflate(R.layout.dialog_import_loading, null)
        val tvStatus = dialogView.findViewById<TextView>(R.id.tvImportStatus)
        val progressBar = dialogView.findViewById<android.widget.ProgressBar>(R.id.importProgressBar)
        tvStatus.text = "Importing data..."
        progressBar.isIndeterminate = true

        val dialog = android.app.AlertDialog.Builder(this)
            .setView(dialogView)
            .setCancelable(false)
            .create()

        dialog.show()

        lifecycleScope.launch(Dispatchers.IO) {
            var isSuccess = false
            try {
                contentResolver.openInputStream(uri)?.use { input ->
                    val zipIn = ZipInputStream(input)
                    var entry = zipIn.nextEntry
                    while (entry != null) {
                        val filePath = entry.name
                        // Security check for Zip Slip
                        if (filePath.contains("..")) {
                            entry = zipIn.nextEntry
                            continue
                        }

                        var targetFile: File? = null

                        if (filePath.startsWith("shared_prefs/")) {
                            if (filePath.contains("style_prefs.xml") && cbStyle.isChecked) {
                                 targetFile = File(dataDir, filePath)
                            } else if (filePath.contains("font_prefs.xml") && cbFavorite.isChecked) {
                                 targetFile = File(dataDir, filePath)
                            } else if (filePath.contains("warp_preset_prefs.xml") && cbWarpPreset.isChecked) {
                                 targetFile = File(dataDir, filePath)
                            } else if (filePath.contains("sfx_preset_prefs.xml") && cbSfxPreset.isChecked) {
                                 targetFile = File(dataDir, filePath)
                            }
                        } else if (filePath.startsWith("files/fonts/") && cbMyFont.isChecked) {
                            targetFile = File(filesDir, "fonts/${File(filePath).name}")
                        }

                        if (targetFile != null) {
                            targetFile.parentFile?.mkdirs()
                            FileOutputStream(targetFile).use { out ->
                                zipIn.copyTo(out)
                            }
                        }

                        zipIn.closeEntry()
                        entry = zipIn.nextEntry
                    }
                }

                // Reload StyleManager and WarpPresetManager in-memory data if imported
                if (cbStyle.isChecked) {
                    com.astral.typer.utils.StyleManager.reload(this@SettingsActivity)
                }
                if (cbWarpPreset.isChecked) {
                    com.astral.typer.utils.WarpPresetManager.reload(this@SettingsActivity)
                }
                if (cbSfxPreset.isChecked) {
                    com.astral.typer.utils.SfxPresetManager.reload(this@SettingsActivity)
                }

                isSuccess = true
            } catch (e: Exception) {
                e.printStackTrace()
            }

            withContext(Dispatchers.Main) {
                dialog.dismiss()
                if (isSuccess) {
                    Toast.makeText(this@SettingsActivity, "Import Successful. Restarting...", Toast.LENGTH_SHORT).show()
                    val intent = packageManager.getLaunchIntentForPackage(packageName)
                    if (intent != null) {
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                        startActivity(intent)
                    }
                    finishAffinity()
                } else {
                    Toast.makeText(this@SettingsActivity, "Import Failed", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    /**
     * Wires one 3rd-party inpaint provider. The checkbox decides whether it appears in the
     * inpainting engine list, and its credential fields are only visible while it is enabled.
     */
    private fun setupAiProvider(
        enabledId: Int,
        fieldsId: Int,
        apiKeyId: Int,
        modelId: Int,
        provider: com.astral.typer.utils.AiInpaintProvider
    ) {
        val prefs = getSharedPreferences("settings_prefs", MODE_PRIVATE)
        val checkbox = findViewById<android.widget.CheckBox>(enabledId)
        val fields = findViewById<android.view.View>(fieldsId)
        val apiKey = findViewById<android.widget.EditText>(apiKeyId)
        val model = findViewById<android.widget.EditText>(modelId)

        val savedModel = prefs.getString(provider.prefModel, null)?.trim().orEmpty()
            .ifEmpty { provider.defaultModel }
        model.setText(savedModel)
        prefs.edit().putString(provider.prefModel, savedModel).apply()
        apiKey.setText(prefs.getString(provider.prefApiKey, "").orEmpty())

        val enabled = prefs.getBoolean(provider.prefEnabled, false)
        checkbox.isChecked = enabled
        fields.visibility = if (enabled) android.view.View.VISIBLE else android.view.View.GONE

        checkbox.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(provider.prefEnabled, isChecked).apply()
            fields.visibility = if (isChecked) android.view.View.VISIBLE else android.view.View.GONE
        }

        apiKey.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) {
                prefs.edit()
                    .putString(provider.prefApiKey, s?.toString()?.trim().orEmpty())
                    .apply()
            }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })

        model.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) {
                val value = s?.toString()?.trim().orEmpty()
                    .ifEmpty { provider.defaultModel }
                prefs.edit().putString(provider.prefModel, value).apply()
            }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun showTextMenuOrderDialog() {
        val prefs = getSharedPreferences(com.astral.typer.utils.BottomMenuOrder.PREFS_NAME, MODE_PRIVATE)
        val allEntries = com.astral.typer.utils.BottomMenuOrder.entries
        val items = com.astral.typer.utils.BottomMenuOrder.loadOrder(prefs)
            .mapNotNull { key -> allEntries.firstOrNull { it.key == key } }
            .toMutableList()

        val recyclerView = androidx.recyclerview.widget.RecyclerView(this).apply {
            layoutManager = androidx.recyclerview.widget.LinearLayoutManager(this@SettingsActivity)
            setPadding(0, dp(8), 0, dp(8))
            clipToPadding = false
            layoutParams = android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                dp(380)
            )
        }

        val adapter = object : androidx.recyclerview.widget.RecyclerView.Adapter<androidx.recyclerview.widget.RecyclerView.ViewHolder>() {
            override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): androidx.recyclerview.widget.RecyclerView.ViewHolder {
                val row = android.widget.LinearLayout(this@SettingsActivity).apply {
                    orientation = android.widget.LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    setPadding(dp(20), dp(12), dp(20), dp(12))
                    layoutParams = androidx.recyclerview.widget.RecyclerView.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                }
                val label = TextView(this@SettingsActivity).apply {
                    layoutParams = android.widget.LinearLayout.LayoutParams(
                        0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                    )
                    textSize = 15f
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@SettingsActivity, R.attr.appTextColorPrimary))
                }
                val handle = TextView(this@SettingsActivity).apply {
                    text = "\u2630"
                    textSize = 18f
                    setPadding(dp(12), 0, 0, 0)
                    setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(this@SettingsActivity, R.attr.appTextColorSecondary))
                }
                row.addView(label)
                row.addView(handle)
                return object : androidx.recyclerview.widget.RecyclerView.ViewHolder(row) {}
            }

            override fun onBindViewHolder(holder: androidx.recyclerview.widget.RecyclerView.ViewHolder, position: Int) {
                val row = holder.itemView as android.widget.LinearLayout
                (row.getChildAt(0) as TextView).text = items[position].label
            }

            override fun getItemCount(): Int = items.size
        }
        recyclerView.adapter = adapter

        val touchHelper = androidx.recyclerview.widget.ItemTouchHelper(
            object : androidx.recyclerview.widget.ItemTouchHelper.SimpleCallback(
                androidx.recyclerview.widget.ItemTouchHelper.UP or androidx.recyclerview.widget.ItemTouchHelper.DOWN,
                0
            ) {
                override fun onMove(
                    recyclerView: androidx.recyclerview.widget.RecyclerView,
                    viewHolder: androidx.recyclerview.widget.RecyclerView.ViewHolder,
                    target: androidx.recyclerview.widget.RecyclerView.ViewHolder
                ): Boolean {
                    val from = recyclerView.getChildAdapterPosition(viewHolder.itemView)
                    val to = recyclerView.getChildAdapterPosition(target.itemView)
                    if (from == androidx.recyclerview.widget.RecyclerView.NO_POSITION || to == androidx.recyclerview.widget.RecyclerView.NO_POSITION) return false
                    items.add(to, items.removeAt(from))
                    adapter.notifyItemMoved(from, to)
                    return true
                }

                override fun onSwiped(viewHolder: androidx.recyclerview.widget.RecyclerView.ViewHolder, direction: Int) {}
            }
        )
        touchHelper.attachToRecyclerView(recyclerView)

        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Urutan Menu Text Layer")
            .setView(recyclerView)
            .setPositiveButton("Simpan", null)
            .setNegativeButton("Batal", null)
            .setNeutralButton("Reset Default", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                com.astral.typer.utils.BottomMenuOrder.saveOrder(prefs, items.map { it.key })
                Toast.makeText(this, "Urutan menu disimpan", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                com.astral.typer.utils.BottomMenuOrder.resetOrder(prefs)
                items.clear()
                items.addAll(allEntries)
                adapter.notifyDataSetChanged()
                Toast.makeText(this, "Urutan menu dikembalikan ke default", Toast.LENGTH_SHORT).show()
            }
        }
        dialog.show()
    }

    private fun setupAutoTranslateSettings(prefs: android.content.SharedPreferences) {
        val spinnerProvider = findViewById<android.widget.Spinner>(R.id.spinnerAutoTranslateProvider)
        val etBaseUrl = findViewById<android.widget.EditText>(R.id.etAutoTranslateBaseUrl)
        val etApiKey = findViewById<android.widget.EditText>(R.id.etAutoTranslateApiKey)
        val etModel = findViewById<android.widget.EditText>(R.id.etAutoTranslateModel)
        val btnFetchModels = findViewById<android.widget.Button>(R.id.btnFetchAutoTranslateModels)
        val cbIsVision = findViewById<android.widget.CheckBox>(R.id.cbAutoTranslateIsVision)
        val layoutOcrFields = findViewById<android.widget.LinearLayout>(R.id.layoutAutoTranslateOcrFields)
        val etOcrBaseUrl = findViewById<android.widget.EditText>(R.id.etAutoTranslateOcrBaseUrl)
        val etOcrApiKey = findViewById<android.widget.EditText>(R.id.etAutoTranslateOcrApiKey)
        val etOcrModel = findViewById<android.widget.EditText>(R.id.etAutoTranslateOcrModel)
        val etTargetLang = findViewById<android.widget.EditText>(R.id.etAutoTranslateTargetLang)
        val etTone = findViewById<android.widget.EditText>(R.id.etAutoTranslateTone)
        val etGlossary = findViewById<android.widget.EditText>(R.id.etAutoTranslateGlossary)
        val etCustomPrompt = findViewById<android.widget.EditText>(R.id.etAutoTranslateCustomPrompt)
        val btnTest = findViewById<android.widget.Button>(R.id.btnTestAutoTranslateApi)
        val tvTestStatus = findViewById<android.widget.TextView>(R.id.tvAutoTranslateTestStatus)

        val presets = com.astral.typer.utils.OpenAiTranslateClient.ProviderPreset.values()
        val presetAdapter = android.widget.ArrayAdapter(this, R.layout.item_spinner, presets.map { it.displayName })
        presetAdapter.setDropDownViewResource(R.layout.item_spinner_dropdown)
        spinnerProvider.adapter = presetAdapter

        val client = com.astral.typer.utils.OpenAiTranslateClient(this)
        val currentPreset = client.getProviderPreset()
        var suppressPresetOverwrite = true
        spinnerProvider.setSelection(presets.indexOf(currentPreset).coerceAtLeast(0))

        etBaseUrl.setText(prefs.getString(com.astral.typer.utils.OpenAiTranslateClient.KEY_BASE_URL, currentPreset.defaultBaseUrl))
        etApiKey.setText(prefs.getString(com.astral.typer.utils.OpenAiTranslateClient.KEY_API_KEY, ""))
        etModel.setText(prefs.getString(com.astral.typer.utils.OpenAiTranslateClient.KEY_MODEL, currentPreset.defaultModel))
        val isVision = prefs.getBoolean(com.astral.typer.utils.OpenAiTranslateClient.KEY_IS_VISION, currentPreset.defaultVision)
        cbIsVision.isChecked = isVision
        layoutOcrFields.visibility = if (isVision) android.view.View.GONE else android.view.View.VISIBLE

        etOcrBaseUrl.setText(prefs.getString(com.astral.typer.utils.OpenAiTranslateClient.KEY_OCR_BASE_URL, ""))
        etOcrApiKey.setText(prefs.getString(com.astral.typer.utils.OpenAiTranslateClient.KEY_OCR_API_KEY, ""))
        etOcrModel.setText(prefs.getString(com.astral.typer.utils.OpenAiTranslateClient.KEY_OCR_MODEL, ""))
        etTargetLang.setText(prefs.getString(com.astral.typer.utils.OpenAiTranslateClient.KEY_TARGET_LANG, "Indonesian"))
        etTone.setText(prefs.getString(com.astral.typer.utils.OpenAiTranslateClient.KEY_TONE, "Natural Comic / Webtoon"))
        etGlossary.setText(prefs.getString(com.astral.typer.utils.OpenAiTranslateClient.KEY_GLOSSARY, ""))
        etCustomPrompt.setText(prefs.getString(com.astral.typer.utils.OpenAiTranslateClient.KEY_CUSTOM_PROMPT, ""))

        fun bindPref(editText: android.widget.EditText, key: String) {
            editText.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) {
                    prefs.edit().putString(key, s?.toString()?.trim().orEmpty()).apply()
                }
            })
        }

        bindPref(etBaseUrl, com.astral.typer.utils.OpenAiTranslateClient.KEY_BASE_URL)
        bindPref(etApiKey, com.astral.typer.utils.OpenAiTranslateClient.KEY_API_KEY)
        bindPref(etModel, com.astral.typer.utils.OpenAiTranslateClient.KEY_MODEL)
        bindPref(etOcrBaseUrl, com.astral.typer.utils.OpenAiTranslateClient.KEY_OCR_BASE_URL)
        bindPref(etOcrApiKey, com.astral.typer.utils.OpenAiTranslateClient.KEY_OCR_API_KEY)
        bindPref(etOcrModel, com.astral.typer.utils.OpenAiTranslateClient.KEY_OCR_MODEL)
        bindPref(etTargetLang, com.astral.typer.utils.OpenAiTranslateClient.KEY_TARGET_LANG)
        bindPref(etTone, com.astral.typer.utils.OpenAiTranslateClient.KEY_TONE)
        bindPref(etGlossary, com.astral.typer.utils.OpenAiTranslateClient.KEY_GLOSSARY)
        bindPref(etCustomPrompt, com.astral.typer.utils.OpenAiTranslateClient.KEY_CUSTOM_PROMPT)

        cbIsVision.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean(com.astral.typer.utils.OpenAiTranslateClient.KEY_IS_VISION, checked).apply()
            layoutOcrFields.visibility = if (checked) android.view.View.GONE else android.view.View.VISIBLE
        }

        spinnerProvider.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: android.view.View?, pos: Int, id: Long) {
                val chosen = presets[pos]
                prefs.edit().putString(com.astral.typer.utils.OpenAiTranslateClient.KEY_PROVIDER, chosen.name).apply()
                if (suppressPresetOverwrite) {
                    suppressPresetOverwrite = false
                    return
                }
                if (chosen != com.astral.typer.utils.OpenAiTranslateClient.ProviderPreset.CUSTOM) {
                    etBaseUrl.setText(chosen.defaultBaseUrl)
                    etModel.setText(chosen.defaultModel)
                    cbIsVision.isChecked = chosen.defaultVision
                }
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }

        btnFetchModels.setOnClickListener {
            val baseUrl = etBaseUrl.text.toString().trim()
            val apiKey = etApiKey.text.toString().trim()
            if (baseUrl.isEmpty()) {
                Toast.makeText(this, "Enter Base URL first", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            btnFetchModels.isEnabled = false
            tvTestStatus.text = "Fetching models..."
            lifecycleScope.launch {
                val result = client.fetchModels(baseUrl, apiKey)
                btnFetchModels.isEnabled = true
                result.onSuccess { models ->
                    if (models.isEmpty()) {
                        tvTestStatus.text = "No models returned by endpoint."
                    } else {
                        tvTestStatus.text = "Loaded ${models.size} models."
                        val arr = models.toTypedArray()
                        androidx.appcompat.app.AlertDialog.Builder(this@SettingsActivity)
                            .setTitle("Select Model (${models.size})")
                            .setItems(arr) { _, which ->
                                etModel.setText(arr[which])
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                }.onFailure { err ->
                    tvTestStatus.text = "Fetch failed: ${err.message}"
                }
            }
        }

        btnTest.setOnClickListener {
            btnTest.isEnabled = false
            tvTestStatus.text = "Testing connection..."
            lifecycleScope.launch {
                val result = client.testConnection()
                btnTest.isEnabled = true
                result.onSuccess { msg ->
                    tvTestStatus.text = msg
                }.onFailure { err ->
                    tvTestStatus.text = "Failed: ${err.message}"
                }
            }
        }
    }
}
