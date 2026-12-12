package com.astral.typer.utils

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import com.astral.typer.R
import com.astral.typer.SettingsActivity

/**
 * Shared UI helper for launching the Auto Translate configuration dialog and displaying
 * the intuitive multi-stage progress dialog in both EditorActivity (single) and RecentActivity (batch).
 */
object AutoTranslateUiHelper {

    private const val PREFS_NAME = "settings_prefs"
    private const val PREF_DETECTION_MODE = "at_last_detection_mode"
    private const val PREF_CLEANING_ENGINE = "at_last_cleaning_engine"
    private const val PREF_INCLUDE_OUTSIDE = "at_last_include_outside"
    private const val PREF_INCLUDE_SFX = "at_last_include_sfx"
    private const val PREF_VISUAL_CONTEXT = "at_last_visual_context"
    private const val PREF_STORY_CONTEXT = "at_last_story_context"
    private const val PREF_KEEP_MASK = "at_last_keep_mask"
    private const val PREF_SMART_RESHAPE = "at_last_smart_reshape"

    class ProgressController(
        val dialog: AlertDialog,
        private val context: Context,
        private val tvTitle: TextView,
        private val tvPercent: TextView,
        private val tvBatchInfo: TextView,
        private val pbProgress: ProgressBar,
        private val tvDetail: TextView,
        private val stepViews: List<TextView>
    ) {
        private val accentColor = ThemeUtils.getColorFromAttr(context, android.R.attr.colorAccent)
        private val secondaryColor = ThemeUtils.getColorFromAttr(context, R.attr.appTextColorSecondary)
        private val primaryColor = ThemeUtils.getColorFromAttr(context, R.attr.appTextColorPrimary)

        fun update(
            phase: String,
            detail: String,
            percent: Int,
            batchInfo: String? = null
        ) {
            val clamped = percent.coerceIn(0, 100)
            pbProgress.progress = clamped
            tvPercent.text = "$clamped%"
            tvDetail.text = detail

            if (batchInfo != null) {
                tvBatchInfo.visibility = View.VISIBLE
                tvBatchInfo.text = batchInfo
            } else {
                tvBatchInfo.visibility = View.GONE
            }

            val activeStep = when {
                phase.contains("Slic", ignoreCase = true) -> 0
                phase.contains("Detect", ignoreCase = true) && !phase.contains("Translat", ignoreCase = true) -> 1
                phase.contains("Translat", ignoreCase = true) || phase.contains("Vision", ignoreCase = true) -> 2
                phase.contains("Clean", ignoreCase = true) || phase.contains("Inpaint", ignoreCase = true) -> 3
                phase.contains("Typeset", ignoreCase = true) || phase.contains("Done", ignoreCase = true) -> 4
                else -> 1
            }

            stepViews.forEachIndexed { idx, tv ->
                when {
                    idx < activeStep -> {
                        tv.setTextColor(primaryColor)
                        tv.setTypeface(null, Typeface.NORMAL)
                    }
                    idx == activeStep -> {
                        tv.setTextColor(accentColor)
                        tv.setTypeface(null, Typeface.BOLD)
                    }
                    else -> {
                        tv.setTextColor(secondaryColor)
                        tv.setTypeface(null, Typeface.NORMAL)
                    }
                }
            }
        }

        fun dismiss() {
            if (dialog.isShowing) dialog.dismiss()
        }
    }

    fun showConfigDialog(
        context: Context,
        title: String = "Auto Translate (OpenAI API)",
        positiveButtonText: String = "Translate Now",
        defaultKeepMaskLayer: Boolean = true,
        onStart: (AutoTranslateWorkflow.Config) -> Unit
    ) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val apiClient = OpenAiTranslateClient(context)
        val bubbleProcessor = BubbleDetectorProcessor(context)
        StyleManager.init(context)

        val view = LayoutInflater.from(context).inflate(R.layout.dialog_auto_translate_config, null)
        val tvApiSummary = view.findViewById<TextView>(R.id.tvAutoTranslateApiSummary)
        val tvLangSummary = view.findViewById<TextView>(R.id.tvAutoTranslateLangSummary)
        val btnApiSetup = view.findViewById<Button>(R.id.btnOpenAutoTranslateApiSettings)

        val spinnerDetect = view.findViewById<Spinner>(R.id.spinnerAtDetectionMode)
        val spinnerClean = view.findViewById<Spinner>(R.id.spinnerAtCleaningEngine)
        val cbOutside = view.findViewById<CheckBox>(R.id.cbAtIncludeOutside)
        val cbSfx = view.findViewById<CheckBox>(R.id.cbAtIncludeSfx)
        val cbVisual = view.findViewById<CheckBox>(R.id.cbAtVisualContext)
        val cbStory = view.findViewById<CheckBox>(R.id.cbAtStoryContext)
        val cbKeepMask = view.findViewById<CheckBox>(R.id.cbAtKeepMaskLayer)
        val cbSmartReshape = view.findViewById<CheckBox>(R.id.cbAtSmartReshape)

        val spinnerStyleDialogue = view.findViewById<Spinner>(R.id.spinnerAtStyleDialogue)
        val spinnerStyleNarration = view.findViewById<Spinner>(R.id.spinnerAtStyleNarration)
        val spinnerStyleShout = view.findViewById<Spinner>(R.id.spinnerAtStyleShout)
        val spinnerStyleOutside = view.findViewById<Spinner>(R.id.spinnerAtStyleOutside)

        if (apiClient.isConfigured()) {
            val modeTag = if (apiClient.isVisionModel()) "Vision" else "Text + OCR"
            tvApiSummary.text = "${apiClient.getModel()} ($modeTag)"
            tvLangSummary.text = "Target: ${apiClient.getTargetLanguage()} • ${apiClient.getTone()}"
        } else {
            tvApiSummary.text = "API Not Configured"
            tvLangSummary.text = "Tap API Setup to enter Base URL, Key & Model"
        }

        // Detection Mode options
        val detectModes = listOf(
            AutoTranslateWorkflow.DetectionMode.HYBRID,
            AutoTranslateWorkflow.DetectionMode.CLOUD_ONLY
        )
        val detectLabels = detectModes.map { m ->
            if (m == AutoTranslateWorkflow.DetectionMode.HYBRID && !bubbleProcessor.isModelAvailable()) {
                "${m.displayName} (Auto-fallback to Cloud)"
            } else {
                m.displayName
            }
        }
        spinnerDetect.adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, detectLabels)
        val savedDetectName = prefs.getString(PREF_DETECTION_MODE, AutoTranslateWorkflow.DetectionMode.HYBRID.name)
        val savedDetectIdx = detectModes.indexOfFirst { it.name == savedDetectName }.coerceAtLeast(0)
        spinnerDetect.setSelection(savedDetectIdx)

        // Cleaning Engine options (including enabled 3rd-party Cloud Inpaint engines!)
        val cleaningOptions = mutableListOf<Pair<String, InpaintManager.Engine?>>(
            "Hybrid (Smart Solid + LaMa)" to InpaintManager.Engine.HYBRID,
            "Smart Solid Fill (Fast / Low RAM)" to InpaintManager.Engine.SMART_SOLID,
            "OpenCV Telea (Light / No AI)" to InpaintManager.Engine.OPENCV,
            "LaMa Local AI" to InpaintManager.Engine.LAMA,
            "Content-Aware (PatchMatch)" to InpaintManager.Engine.PATCHMATCH
        )
        for (provider in AiInpaintProvider.values()) {
            val client = AiInpaintClient(context, provider)
            if (client.isEnabled() && client.isConfigured()) {
                val eng = when (provider) {
                    AiInpaintProvider.WAVESPEED -> InpaintManager.Engine.WAVESPEED
                    AiInpaintProvider.FAL -> InpaintManager.Engine.FAL
                    AiInpaintProvider.AGNES -> InpaintManager.Engine.AGNES
                    AiInpaintProvider.RUNWARE -> InpaintManager.Engine.RUNWARE
                    AiInpaintProvider.POLLINATIONS -> InpaintManager.Engine.POLLINATIONS
                }
                cleaningOptions.add("${provider.displayName} (Cloud)" to eng)
            }
        }
        cleaningOptions.add("None (Text Layers Only)" to null)

        spinnerClean.adapter = ArrayAdapter(
            context,
            android.R.layout.simple_spinner_dropdown_item,
            cleaningOptions.map { it.first }
        )
        val savedCleanName = prefs.getString(PREF_CLEANING_ENGINE, InpaintManager.Engine.HYBRID.name)
        val savedCleanIdx = cleaningOptions.indexOfFirst { (it.second?.name ?: "NONE") == savedCleanName }.coerceAtLeast(0)
        spinnerClean.setSelection(savedCleanIdx)

        // Restore checkboxes
        cbOutside.isChecked = prefs.getBoolean(PREF_INCLUDE_OUTSIDE, true)
        cbSfx.isChecked = prefs.getBoolean(PREF_INCLUDE_SFX, false)
        cbVisual.isChecked = prefs.getBoolean(PREF_VISUAL_CONTEXT, true)
        cbStory.isChecked = prefs.getBoolean(PREF_STORY_CONTEXT, true)
        cbKeepMask.isChecked = prefs.getBoolean(PREF_KEEP_MASK, defaultKeepMaskLayer)
        cbSmartReshape.isChecked = prefs.getBoolean(PREF_SMART_RESHAPE, true)

        // Populate style spinners
        val savedStyles = StyleManager.getSavedStyles()
        val styleNames = listOf("Auto / Default") + savedStyles.map { it.name }
        val styleAdapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, styleNames)
        spinnerStyleDialogue.adapter = styleAdapter
        spinnerStyleNarration.adapter = styleAdapter
        spinnerStyleShout.adapter = styleAdapter
        spinnerStyleOutside.adapter = styleAdapter

        val dialog = AlertDialog.Builder(context)
            .setTitle(title)
            .setView(view)
            .setPositiveButton(positiveButtonText, null)
            .setNegativeButton("Cancel", null)
            .create()

        btnApiSetup.setOnClickListener {
            dialog.dismiss()
            context.startActivity(Intent(context, SettingsActivity::class.java))
        }

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (!apiClient.isConfigured()) {
                    Toast.makeText(
                        context,
                        "Please configure Base URL & Model in API Setup first.",
                        Toast.LENGTH_LONG
                    ).show()
                    return@setOnClickListener
                }

                val chosenDetect = detectModes[spinnerDetect.selectedItemPosition.coerceIn(detectModes.indices)]
                val chosenClean = cleaningOptions[spinnerClean.selectedItemPosition.coerceIn(cleaningOptions.indices)].second

                prefs.edit()
                    .putString(PREF_DETECTION_MODE, chosenDetect.name)
                    .putString(PREF_CLEANING_ENGINE, chosenClean?.name ?: "NONE")
                    .putBoolean(PREF_INCLUDE_OUTSIDE, cbOutside.isChecked)
                    .putBoolean(PREF_INCLUDE_SFX, cbSfx.isChecked)
                    .putBoolean(PREF_VISUAL_CONTEXT, cbVisual.isChecked)
                    .putBoolean(PREF_STORY_CONTEXT, cbStory.isChecked)
                    .putBoolean(PREF_KEEP_MASK, cbKeepMask.isChecked)
                    .putBoolean(PREF_SMART_RESHAPE, cbSmartReshape.isChecked)
                    .apply()

                fun selectedStyle(spinner: Spinner): StyleManager.StyleModel? {
                    val pos = spinner.selectedItemPosition
                    return if (pos > 0 && pos - 1 < savedStyles.size) savedStyles[pos - 1] else null
                }

                val config = AutoTranslateWorkflow.Config(
                    detectionMode = chosenDetect,
                    cleaningEngine = chosenClean,
                    keepMaskLayer = cbKeepMask.isChecked,
                    includeOutsideText = cbOutside.isChecked,
                    includeSfx = cbSfx.isChecked,
                    useVisualContext = cbVisual.isChecked,
                    useStoryContext = cbStory.isChecked,
                    smartReshape = cbSmartReshape.isChecked,
                    maskPadding = prefs.getInt("inpaint_text_padding", 2).coerceAtLeast(2),
                    dialogueStyle = selectedStyle(spinnerStyleDialogue),
                    narrationStyle = selectedStyle(spinnerStyleNarration),
                    shoutStyle = selectedStyle(spinnerStyleShout),
                    outsideStyle = selectedStyle(spinnerStyleOutside)
                )

                dialog.dismiss()
                onStart(config)
            }
        }

        dialog.show()
    }

    fun showProgressDialog(
        context: Context,
        title: String = "Auto Translate",
        onCancel: () -> Unit
    ): ProgressController {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_auto_translate_progress, null)
        val tvTitle = view.findViewById<TextView>(R.id.tvAtProgressTitle)
        val tvPercent = view.findViewById<TextView>(R.id.tvAtProgressPercent)
        val tvBatchInfo = view.findViewById<TextView>(R.id.tvAtBatchPageInfo)
        val pbProgress = view.findViewById<ProgressBar>(R.id.pbAtProgress)
        val tvDetail = view.findViewById<TextView>(R.id.tvAtProgressDetail)
        val btnCancel = view.findViewById<Button>(R.id.btnAtCancel)

        val stepViews = listOf<TextView>(
            view.findViewById(R.id.tvStepSlice),
            view.findViewById(R.id.tvStepDetect),
            view.findViewById(R.id.tvStepTranslate),
            view.findViewById(R.id.tvStepClean),
            view.findViewById(R.id.tvStepTypeset)
        )

        tvTitle.text = title

        val dialog = AlertDialog.Builder(context)
            .setView(view)
            .setCancelable(false)
            .create()

        btnCancel.setOnClickListener {
            btnCancel.isEnabled = false
            tvDetail.text = "Cancelling..."
            onCancel()
        }

        dialog.show()
        return ProgressController(dialog, context, tvTitle, tvPercent, tvBatchInfo, pbProgress, tvDetail, stepViews)
    }
}
