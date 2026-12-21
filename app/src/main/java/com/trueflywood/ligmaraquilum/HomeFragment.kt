package com.trueflywood.ligmaraquilum

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import com.trueflywood.ligmaraquilum.ligmar.LigmarRepository
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceContext
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceOutcome
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceRunLog
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceRunLogStore
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceService
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceTrigger
import com.trueflywood.ligmaraquilum.ligmar.advice.PlaceDecision
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.vision.SharedScreenshotRecognizer
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HomeFragment : Fragment() {
    private lateinit var api: AquilumApi
    private lateinit var output: TextView
    private lateinit var screenshotCount: TextView
    private lateinit var screenshotScroll: View
    private lateinit var screenshotStrip: LinearLayout
    private lateinit var screenshotActions: View
    private lateinit var clearShare: Button
    private lateinit var recognizeShare: Button
    private lateinit var pickFromGallery: Button
    private lateinit var recognitionHeader: TextView
    private lateinit var recognitionResults: LinearLayout
    private lateinit var adviceHeader: TextView
    private lateinit var adviceResults: LinearLayout
    private lateinit var advicePlacesHeader: TextView
    private lateinit var advicePlaces: LinearLayout
    private lateinit var adviceDismantleHeader: TextView
    private lateinit var adviceDismantle: LinearLayout
    private lateinit var exportAdviceLog: Button
    private lateinit var characterSpinner: Spinner

    private val inboxViewModel: ScreenshotInboxViewModel by viewModels()

    private var screenshots: List<SharedImageStore.Item> = emptyList()
    private var pendingShareIntent: Intent? = null
    private var recognizing = false
    private var suppressCharacterCallback = false
    private var lastRecognizedCards: List<SharedScreenshotRecognizer.Card> = emptyList()
    private val iconBitmaps = ArrayList<Bitmap>()
    private val thumbBitmaps = ArrayList<Bitmap>()
    private val adviceService = AdviceService()

    private val requestAccess = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!isAdded) return@registerForActivityResult
        if (granted) {
            setStatus(null)
        } else {
            setStatus("Нужен доступ к базе Aquilum.\n\n${getString(R.string.permission_why)}")
        }
    }

    private val pickImages = registerForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(),
    ) { uris ->
        if (!isAdded) return@registerForActivityResult
        if (uris.isEmpty()) {
            setStatus(getString(R.string.pick_cancelled))
            return@registerForActivityResult
        }
        val toImport = inboxViewModel.takePickerUris(uris)
        if (toImport.isEmpty()) {
            renderScreenshots(SharedImageStore.list(requireContext()))
            return@registerForActivityResult
        }
        importImageUris(toImport, fromGallery = true)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_home, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        applyBottomInset(view.findViewById(R.id.homeRoot))

        api = AquilumApi(requireContext())
        output = view.findViewById(R.id.output)
        screenshotCount = view.findViewById(R.id.screenshotCount)
        screenshotScroll = view.findViewById(R.id.screenshotScroll)
        screenshotStrip = view.findViewById(R.id.screenshotStrip)
        screenshotActions = view.findViewById(R.id.screenshotActions)
        clearShare = view.findViewById(R.id.clearShare)
        recognizeShare = view.findViewById(R.id.recognizeShare)
        pickFromGallery = view.findViewById(R.id.pickFromGallery)
        recognitionHeader = view.findViewById(R.id.recognitionHeader)
        recognitionResults = view.findViewById(R.id.recognitionResults)
        adviceHeader = view.findViewById(R.id.adviceHeader)
        adviceResults = view.findViewById(R.id.adviceResults)
        advicePlacesHeader = view.findViewById(R.id.advicePlacesHeader)
        advicePlaces = view.findViewById(R.id.advicePlaces)
        adviceDismantleHeader = view.findViewById(R.id.adviceDismantleHeader)
        adviceDismantle = view.findViewById(R.id.adviceDismantle)
        exportAdviceLog = view.findViewById(R.id.exportAdviceLog)
        characterSpinner = view.findViewById(R.id.characterSpinner)
        bindCharacterSpinner()

        clearShare.setOnClickListener {
            SharedImageStore.clear(requireContext())
            inboxViewModel.onSelectionCleared()
            lastRecognizedCards = emptyList()
            clearRecognitionResults()
            clearAdviceResults()
            AdviceRunLogStore.clear(requireContext().filesDir)
            refreshExportAdviceLogButton()
            renderScreenshots(emptyList())
            setStatus(getString(R.string.screenshots_cleared))
        }
        recognizeShare.setOnClickListener { recognizeScreenshots() }
        exportAdviceLog.setOnClickListener { shareAdviceLog() }
        refreshExportAdviceLogButton()
        pickFromGallery.setOnClickListener {
            inboxViewModel.onPickerLaunch()
            pickImages.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        }

        renderScreenshots(SharedImageStore.list(requireContext()))

        val share = pendingShareIntent
        pendingShareIntent = null
        if (share != null && isShareIntent(share)) {
            handleShareIntent(share)
        } else {
            ensureReadyThen { setStatus(null) }
        }
    }

    fun receiveShareIntent(intent: Intent) {
        if (!isAdded || view == null) {
            pendingShareIntent = intent
            return
        }
        handleShareIntent(intent)
    }

    private fun isShareIntent(intent: Intent?): Boolean {
        val action = intent?.action ?: return false
        return action == Intent.ACTION_SEND || action == Intent.ACTION_SEND_MULTIPLE
    }

    private fun handleShareIntent(intent: Intent?) {
        val uris = SharedImageStore.extractStreamUris(intent)
        if (uris.isEmpty()) {
            setStatus(getString(R.string.share_failed))
            return
        }
        val toImport = inboxViewModel.takeShareUris(uris)
        if (toImport.isEmpty()) {
            renderScreenshots(SharedImageStore.list(requireContext()))
            return
        }
        importImageUris(toImport, fromGallery = false)
    }

    private fun importImageUris(uris: List<Uri>, fromGallery: Boolean) {
        setStatus(
            if (fromGallery) {
                getString(R.string.pick_importing, uris.size)
            } else {
                "Сохраняю скриншоты (${uris.size})…"
            },
        )
        viewLifecycleOwner.lifecycleScope.launch {
            val imported = withContext(Dispatchers.IO) {
                runCatching { SharedImageStore.importAll(requireContext(), uris) }
            }
            if (!isAdded) return@launch
            imported.onSuccess { items ->
                renderScreenshots(items)
                setStatus(null)
            }.onFailure { error ->
                val failLabel = if (fromGallery) {
                    getString(R.string.pick_from_gallery)
                } else {
                    getString(R.string.share_failed)
                }
                setStatus("$failLabel\n${error.message ?: error}")
                renderScreenshots(SharedImageStore.list(requireContext()))
            }
        }
    }

    private fun renderScreenshots(items: List<SharedImageStore.Item>) {
        screenshots = items
        clearThumbBitmaps()
        screenshotStrip.removeAllViews()
        if (items.isEmpty()) {
            screenshotCount.text = getString(R.string.screenshots_empty)
            screenshotScroll.visibility = View.GONE
            screenshotActions.visibility = View.GONE
            return
        }
        screenshotCount.text = getString(R.string.screenshots_count, items.size)
        screenshotScroll.visibility = View.VISIBLE
        screenshotActions.visibility = View.VISIBLE
        recognizeShare.isEnabled = !recognizing
        val inflater = LayoutInflater.from(requireContext())
        val thumbPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            96f,
            resources.displayMetrics,
        ).toInt().coerceAtLeast(96)
        for (item in items) {
            val thumbRoot = inflater.inflate(R.layout.item_screenshot_thumb, screenshotStrip, false)
            val thumb = thumbRoot.findViewById<ImageView>(R.id.thumb)
            val remove = thumbRoot.findViewById<TextView>(R.id.remove)
            // fitCenter + sampled bitmap: весь кадр в квадрате, без «чёрной заливки» centerCrop.
            val bmp = decodeThumbBitmap(item.file, thumbPx)
            if (bmp != null) {
                thumbBitmaps += bmp
                thumb.setImageBitmap(bmp)
            } else {
                thumb.setImageURI(Uri.fromFile(item.file))
            }
            thumb.scaleType = ImageView.ScaleType.FIT_CENTER
            thumb.setOnClickListener {
                showScreenshotPreview(item.file)
            }
            remove.setOnClickListener {
                val remaining = SharedImageStore.remove(requireContext(), item.id)
                renderScreenshots(remaining)
                setStatus(getString(R.string.screenshot_removed))
            }
            screenshotStrip.addView(thumbRoot)
        }
    }

    private fun decodeThumbBitmap(file: File, targetPx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > targetPx * 2 ||
            bounds.outHeight / sample > targetPx * 2
        ) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }

    private fun clearThumbBitmaps() {
        for (bmp in thumbBitmaps) {
            if (!bmp.isRecycled) bmp.recycle()
        }
        thumbBitmaps.clear()
    }

    private fun showScreenshotPreview(file: File) {
        if (!isAdded || !file.isFile) return
        ScreenshotPreviewDialog.newInstance(file)
            .show(parentFragmentManager, ScreenshotPreviewDialog.TAG)
    }

    private fun recognizeScreenshots() {
        if (recognizing) return
        val items = screenshots.ifEmpty { SharedImageStore.list(requireContext()) }
        if (items.isEmpty()) {
            setStatus(getString(R.string.recognize_empty))
            return
        }
        recognizing = true
        recognizeShare.isEnabled = false
        clearAdviceResults()
        setStatus(getString(R.string.recognize_running))
        viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.Default) {
                val recognizer = SharedScreenshotRecognizer.createDefault(requireContext())
                try {
                    runCatching {
                        val cards = recognizer.recognize(items)
                        enrichRecognitionCards(cards)
                    }
                } finally {
                    recognizer.close()
                }
            }
            if (!isAdded) return@launch
            recognizing = false
            recognizeShare.isEnabled = screenshots.isNotEmpty()
            result.onSuccess { cards ->
                lastRecognizedCards = cards
                renderRecognitionResults(cards)
                setStatus(getString(R.string.advice_running))
                evaluateAdviceForCards(cards)
            }.onFailure { error ->
                lastRecognizedCards = emptyList()
                clearRecognitionResults()
                clearAdviceResults()
                setStatus(
                    getString(
                        R.string.recognize_failed,
                        error.message ?: error.toString(),
                    ),
                )
            }
        }
    }

    /**
     * После распознавания: загрузка персонажей/тайника/библиотеки и [AdviceService].
     * Ошибки Aquilum не роняют OCR — показываем пустой/частичный совет.
     */
    private fun bindCharacterSpinner() {
        val labels = CharacterRole.entries.map { it.displayName }
        characterSpinner.adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            labels,
        )
        characterSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (suppressCharacterCallback) return
                val role = CharacterRole.fromIndex(position)
                val previous = AdvisorSettings.selectedCharacter(requireContext())
                AdvisorSettings.setSelectedCharacter(requireContext(), role)
                if (previous != role && lastRecognizedCards.isNotEmpty() && !recognizing) {
                    setStatus(getString(R.string.advice_running))
                    evaluateAdviceForCards(lastRecognizedCards)
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        val selected = AdvisorSettings.selectedCharacter(requireContext())
        suppressCharacterCallback = true
        characterSpinner.setSelection(CharacterRole.entries.indexOf(selected).coerceAtLeast(0))
        suppressCharacterCallback = false
    }

    private fun evaluateAdviceForCards(cards: List<SharedScreenshotRecognizer.Card>) {
        val appContext = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    maybeSyncBefore()
                    val repo = LigmarRepository(api)
                    val stashPath = LigmarRepository.stashPathFromSettings(appContext)
                    val characterPaths = CharacterRole.entries.map {
                        AdvisorSettings.characterNotePath(appContext, it)
                    }
                    val ctxResult = if (api.hasAccessPermission()) {
                        repo.loadAdviceContext(stashPath, characterPaths)
                    } else {
                        LigmarRepository.Result(
                            value = AdviceContext(),
                            error = "Нет доступа к базе Aquilum",
                        )
                    }
                    val baseCtx = ctxResult.value ?: AdviceContext()
                    val context = baseCtx.copy(
                        profileByClass = AdvisorSettings.adviceProfileByClass(appContext),
                        selectedCharacter = AdvisorSettings.selectedCharacter(appContext).displayName,
                    )
                    val rows = ArrayList<Pair<ParsedItem, AdviceOutcome>>()
                    val runs = ArrayList<AdviceRunLog.Run>()
                    for (card in cards) {
                        val item = card.item
                        if (item.name.isNullOrBlank() &&
                            item.slot == com.trueflywood.ligmaraquilum.ligmar.model.Slot.UNKNOWN
                        ) {
                            continue
                        }
                        val outcomeRow = adviceService.evaluateOutcome(
                            AdviceTrigger.NewItem(item),
                            context,
                        )
                        rows += item to outcomeRow
                        runs += AdviceRunLog.Run(item, outcomeRow, context)
                    }
                    persistAdviceLog(appContext, runs)
                    Triple(rows, context.characters.size, ctxResult.error)
                }
            }
            if (!isAdded) return@launch
            outcome.onSuccess { (rows, characterCount, ctxError) ->
                renderAdviceResults(rows)
                renderPlaceDecisions(rows)
                renderDismantleWhy(rows)
                refreshExportAdviceLogButton()
                if (!ctxError.isNullOrBlank() && characterCount == 0) {
                    setStatus("Не удалось прочитать персонажей из базы. Проверьте Настройки и доступ к Aquilum.")
                } else {
                    setStatus(null)
                }
            }.onFailure { error ->
                clearAdviceResults()
                AdviceRunLogStore.clear(requireContext().filesDir)
                refreshExportAdviceLogButton()
                setStatus(getString(R.string.advice_failed, error.message ?: error.toString()))
            }
        }
    }

    /**
     * После OCR: поиск заметки в `Предметы/` по имени и дополнение ParsedItem из md.
     * Ошибки Aquilum не роняют распознавание — карточка остаётся OCR-only.
     */
    private fun enrichRecognitionCards(
        cards: List<SharedScreenshotRecognizer.Card>,
    ): List<SharedScreenshotRecognizer.Card> {
        if (cards.isEmpty()) return cards
        if (!api.hasAccessPermission()) return cards
        val repo = LigmarRepository(api)
        return cards.map { card ->
            val enrichment = runCatching { repo.enrichParsedItem(card.item) }
                .getOrElse {
                    LigmarRepository.Enrichment(item = card.item, matched = false, error = it.message)
                }
            if (!enrichment.matched) return@map card
            card.copy(
                item = enrichment.item,
                summary = SharedScreenshotRecognizer.formatSummary(
                    enrichment.item,
                    card.multiFrame,
                ),
            )
        }
    }

    private fun renderRecognitionResults(cards: List<SharedScreenshotRecognizer.Card>) {
        clearRecognitionResults()
        if (cards.isEmpty()) {
            recognitionHeader.visibility = View.GONE
            recognitionResults.visibility = View.GONE
            return
        }
        recognitionHeader.visibility = View.VISIBLE
        recognitionResults.visibility = View.VISIBLE
        val inflater = LayoutInflater.from(requireContext())
        for (card in cards) {
            val row = inflater.inflate(R.layout.item_recognition_result, recognitionResults, false)
            val icon = row.findViewById<ImageView>(R.id.resultIcon)
            val summary = row.findViewById<TextView>(R.id.resultSummary)
            val bmp = card.iconBitmap
            if (bmp != null) {
                iconBitmaps += bmp
                icon.setImageBitmap(bmp)
            } else {
                icon.setImageDrawable(null)
            }
            summary.text = card.summary
            recognitionResults.addView(row)
        }
    }

    private fun clearRecognitionResults() {
        recognitionResults.removeAllViews()
        recognitionHeader.visibility = View.GONE
        recognitionResults.visibility = View.GONE
        iconBitmaps.forEach { bmp ->
            if (!bmp.isRecycled) bmp.recycle()
        }
        iconBitmaps.clear()
    }

    private fun renderAdviceResults(rows: List<Pair<ParsedItem, AdviceOutcome>>) {
        if (!::adviceResults.isInitialized) return
        adviceResults.removeAllViews()
        val advice = rows.flatMap { it.second.advice }
        if (advice.isEmpty()) {
            adviceHeader.visibility = View.VISIBLE
            adviceResults.visibility = View.VISIBLE
            val empty = TextView(requireContext()).apply {
                text = getString(R.string.advice_none)
                setPadding(0, 8, 0, 8)
            }
            adviceResults.addView(empty)
            return
        }
        adviceHeader.visibility = View.VISIBLE
        adviceResults.visibility = View.VISIBLE
        val inflater = LayoutInflater.from(requireContext())
        for ((_, outcome) in rows) {
            outcome.advice.forEachIndexed { index, row ->
                val view = inflater.inflate(R.layout.item_advice_row, adviceResults, false)
                view.findViewById<TextView>(R.id.adviceTitle).text = row.displayTitle()
                val whom = view.findViewById<TextView>(R.id.adviceWhom)
                if (!row.whomOrWhere.isNullOrBlank()) {
                    whom.visibility = View.VISIBLE
                    whom.text = getString(R.string.advice_whom, row.whomOrWhere)
                } else {
                    whom.visibility = View.GONE
                }
                view.findViewById<TextView>(R.id.adviceWhy).text = row.why
                val hintView = view.findViewById<TextView>(R.id.adviceCompareHint)
                val hint = outcome.comparisonHint
                if (index == 0 && !hint.isNullOrBlank()) {
                    hintView.visibility = View.VISIBLE
                    hintView.text = hint
                } else {
                    hintView.visibility = View.GONE
                }
                adviceResults.addView(view)
            }
        }
    }

    private fun renderPlaceDecisions(rows: List<Pair<ParsedItem, AdviceOutcome>>) {
        if (!::advicePlaces.isInitialized) return
        advicePlaces.removeAllViews()
        val placesWithItem = rows.mapNotNull { (item, outcome) ->
            if (outcome.placeDecisions.isEmpty()) null else item to outcome.placeDecisions
        }
        if (placesWithItem.isEmpty()) {
            advicePlacesHeader.visibility = View.GONE
            advicePlaces.visibility = View.GONE
            return
        }
        advicePlacesHeader.visibility = View.VISIBLE
        advicePlaces.visibility = View.VISIBLE
        val inflater = LayoutInflater.from(requireContext())
        val multi = placesWithItem.size > 1
        for ((item, places) in placesWithItem) {
            if (multi) {
                val label = TextView(requireContext()).apply {
                    text = getString(
                        R.string.advice_places_item_header,
                        item.name?.trim().orEmpty().ifBlank { "предмет" },
                    )
                    setPadding(0, 10, 0, 4)
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                }
                advicePlaces.addView(label)
            }
            for (place in places) {
                advicePlaces.addView(inflatePlaceDecision(inflater, place))
            }
        }
    }

    private fun inflatePlaceDecision(
        inflater: LayoutInflater,
        place: PlaceDecision,
        parent: ViewGroup = advicePlaces,
        expandCd: Int = R.string.advice_place_expand_cd,
    ): View {
        val view = inflater.inflate(R.layout.item_place_decision, parent, false)
        view.findViewById<TextView>(R.id.placeTitle).text = place.title
        view.findViewById<TextView>(R.id.placeSummary).text = place.summary
        val detail = view.findViewById<TextView>(R.id.placeDetail)
        detail.text = place.detail
        detail.visibility = View.GONE
        val chevron = view.findViewById<TextView>(R.id.placeChevron)
        chevron.text = "▸"
        val header = view.findViewById<View>(R.id.placeHeader)
        header.contentDescription = getString(expandCd)
        header.setOnClickListener {
            val open = detail.visibility != View.VISIBLE
            detail.visibility = if (open) View.VISIBLE else View.GONE
            chevron.text = if (open) "▾" else "▸"
        }
        return view
    }

    private fun renderDismantleWhy(rows: List<Pair<ParsedItem, AdviceOutcome>>) {
        if (!::adviceDismantle.isInitialized) return
        adviceDismantle.removeAllViews()
        val blocks = rows.mapNotNull { (item, outcome) ->
            val why = outcome.dismantleWhy ?: return@mapNotNull null
            item to why
        }
        if (blocks.isEmpty()) {
            adviceDismantleHeader.visibility = View.GONE
            adviceDismantle.visibility = View.GONE
            return
        }
        adviceDismantleHeader.visibility = View.VISIBLE
        adviceDismantle.visibility = View.VISIBLE
        val inflater = LayoutInflater.from(requireContext())
        val multi = blocks.size > 1
        for ((item, place) in blocks) {
            if (multi) {
                val label = TextView(requireContext()).apply {
                    text = getString(
                        R.string.advice_dismantle_item_header,
                        item.name?.trim().orEmpty().ifBlank { "предмет" },
                    )
                    setPadding(0, 10, 0, 4)
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                }
                adviceDismantle.addView(label)
            }
            adviceDismantle.addView(
                inflatePlaceDecision(
                    inflater,
                    place,
                    parent = adviceDismantle,
                    expandCd = R.string.advice_dismantle_expand_cd,
                ),
            )
        }
    }

    private fun clearAdviceResults() {
        if (!::adviceResults.isInitialized) return
        adviceResults.removeAllViews()
        adviceHeader.visibility = View.GONE
        adviceResults.visibility = View.GONE
        if (::advicePlaces.isInitialized) {
            advicePlaces.removeAllViews()
            advicePlacesHeader.visibility = View.GONE
            advicePlaces.visibility = View.GONE
        }
        if (::adviceDismantle.isInitialized) {
            adviceDismantle.removeAllViews()
            adviceDismantleHeader.visibility = View.GONE
            adviceDismantle.visibility = View.GONE
        }
        if (::exportAdviceLog.isInitialized) {
            exportAdviceLog.visibility = View.GONE
        }
    }

    private fun persistAdviceLog(
        appContext: android.content.Context,
        runs: List<AdviceRunLog.Run>,
    ) {
        val version = runCatching {
            appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName
        }.getOrNull().orEmpty().ifBlank { "?" }
        val text = AdviceRunLog.format(appVersion = version, runs = runs)
        AdviceRunLogStore.write(appContext.filesDir, text)
    }

    private fun refreshExportAdviceLogButton() {
        if (!::exportAdviceLog.isInitialized || !isAdded) return
        val hasLog = AdviceRunLogStore.file(requireContext().filesDir).isFile
        exportAdviceLog.visibility = if (hasLog) View.VISIBLE else View.GONE
    }

    private fun shareAdviceLog() {
        if (!isAdded) return
        val file = AdviceRunLogStore.file(requireContext().filesDir)
        if (!file.isFile) {
            setStatus(getString(R.string.export_advice_log_missing))
            refreshExportAdviceLogButton()
            return
        }
        val uri = FileProvider.getUriForFile(
            requireContext(),
            "${requireContext().packageName}.fileprovider",
            file,
        )
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, getString(R.string.export_advice_log_share))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            startActivity(Intent.createChooser(send, getString(R.string.export_advice_log)))
        }.onFailure {
            setStatus(getString(R.string.export_advice_log_failed))
        }
    }

    override fun onDestroyView() {
        clearRecognitionResults()
        clearAdviceResults()
        clearThumbBitmaps()
        super.onDestroyView()
    }

    private suspend fun maybeSyncBefore() {
        if (!AdvisorSettings.syncBeforeAdvice(requireContext())) return
        withContext(Dispatchers.IO) { api.syncNow(wait = true) }
    }

    private fun ensureReadyThen(block: () -> Unit) {
        val discovery = api.discover()
        if (!discovery.found) {
            setStatus(
                "Aquilum не найден.\n" +
                    "Установите Aquilum и откройте его хотя бы раз.\n" +
                    getString(R.string.permission_why),
            )
            return
        }
        if (!api.hasAccessPermission()) {
            setStatus("${getString(R.string.permission_why)}\n\nЗапрашиваю разрешение…")
            requestAccess.launch(AquilumApi.PERMISSION)
            return
        }
        block()
    }

    private fun setStatus(text: String?) {
        if (!::output.isInitialized) return
        if (text.isNullOrBlank()) {
            output.visibility = View.GONE
            output.text = ""
        } else {
            output.visibility = View.VISIBLE
            output.text = text
        }
    }

    private fun applyBottomInset(root: View) {
        val baseLeft = root.paddingLeft
        val baseTop = root.paddingTop
        val baseRight = root.paddingRight
        val baseBottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(
                baseLeft + bars.left,
                baseTop,
                baseRight + bars.right,
                baseBottom + bars.bottom,
            )
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }
}
