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
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.trueflywood.ligmaraquilum.ligmar.LigmarRepository
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceContext
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceOutcome
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceSnapshots
import com.trueflywood.ligmaraquilum.ligmar.advice.contextForAdvice
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceRunLog
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceRunLogStore
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceService
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceTrigger
import com.trueflywood.ligmaraquilum.ligmar.advice.PlaceDecision
import com.trueflywood.ligmaraquilum.ligmar.advice.StatsReview
import com.trueflywood.ligmaraquilum.ligmar.inventory.InventoryWriter
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.persist.ScreenStateStore
import com.trueflywood.ligmaraquilum.ligmar.vision.SharedScreenshotRecognizer
import com.trueflywood.ligmaraquilum.ligmar.write.ItemNoteWriter
import com.trueflywood.ligmaraquilum.ligmar.write.ItemSaveText
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
    private lateinit var adviceDismantleHeader: TextView
    private lateinit var adviceDismantle: LinearLayout
    private lateinit var exportAdviceLog: Button
    private lateinit var inventoryResults: LinearLayout
    private lateinit var characterSpinner: Spinner
    private lateinit var shareHint: View
    private lateinit var aquilumBanner: View
    private lateinit var aquilumBannerText: TextView
    private lateinit var aquilumBannerAction: Button

    private val inboxViewModel: ScreenshotInboxViewModel by viewModels()

    private var screenshots: List<SharedImageStore.Item> = emptyList()
    private var pendingShareIntent: Intent? = null
    private var recognizing = false
    private var rerunAfterCurrent = false
    private var runGeneration = 0
    private var adviceJob: Job? = null
    private var readinessJob: Job? = null
    private var readiness = AquilumReadiness.READY
    private var suppressCharacterCallback = false
    private var lastRecognizedCards: List<SharedScreenshotRecognizer.Card> = emptyList()
    private val iconBitmaps = ArrayList<Bitmap>()
    private val thumbBitmaps = ArrayList<Bitmap>()
    private val adviceService = AdviceService()
    private var savingItem = false
    private var saveDialog: AlertDialog? = null
    private lateinit var inventory: InventoryFlow
    private var lastAdvice: List<Pair<ParsedItem, AdviceOutcome>> = emptyList()
    /** Ход и итог «Добавить в инвентарь» по карточкам; сохраняется вместе с распознаванием. */
    private var cardStates: MutableList<ScreenStateStore.HomeCardState> = mutableListOf()
    /** Советы после перемещения по карточкам, которые нужно показать после пересоздания экрана. */
    private var pendingCardReviews: List<StatsReview?> = emptyList()
    private val stateRoot: File get() = requireContext().applicationContext.filesDir

    private val requestAccess = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!isAdded || view == null) return@registerForActivityResult
        if (granted) {
            readiness = AquilumReadiness.READY
            refreshReadiness()
            if (screenshots.isNotEmpty() && (recognizing || lastRecognizedCards.isNotEmpty())) {
                startRecognition()
            }
        } else {
            showReadiness(AquilumReadiness.NO_PERMISSION)
        }
    }

    private val pickImages = registerForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(),
    ) { uris ->
        if (!isAdded || view == null) return@registerForActivityResult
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
        inventory = InventoryFlow(this, api)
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
        adviceDismantleHeader = view.findViewById(R.id.adviceDismantleHeader)
        adviceDismantle = view.findViewById(R.id.adviceDismantle)
        exportAdviceLog = view.findViewById(R.id.exportAdviceLog)
        inventoryResults = view.findViewById(R.id.inventoryResults)
        characterSpinner = view.findViewById(R.id.characterSpinner)
        shareHint = view.findViewById(R.id.shareHint)
        aquilumBanner = view.findViewById(R.id.aquilumBanner)
        aquilumBannerText = view.findViewById(R.id.aquilumBannerText)
        aquilumBannerAction = view.findViewById(R.id.aquilumBannerAction)
        aquilumBannerAction.setOnClickListener { onReadinessAction() }
        recognizing = false
        savingItem = false
        rerunAfterCurrent = false
        lastRecognizedCards = emptyList()
        bindCharacterSpinner()

        clearShare.setOnClickListener {
            cancelRun()
            SharedImageStore.clear(requireContext())
            inboxViewModel.onSelectionCleared()
            lastRecognizedCards = emptyList()
            clearRecognitionResults()
            clearAdviceResults()
            AdviceRunLogStore.clear(requireContext().filesDir)
            ScreenStateStore.clearHome(stateRoot)
            refreshExportAdviceLogButton()
            renderScreenshots(emptyList())
            setStatus(getString(R.string.screenshots_cleared))
        }
        recognizeShare.setOnClickListener { startRecognition() }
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
        setStatus(null)
        ensureReady()
        AdviceSnapshots.restore(stateRoot)
        if (share != null && isShareIntent(share)) {
            handleShareIntent(share)
        } else {
            restoreSavedState()
        }
    }

    /** Возвращает на экран распознавание и совет прошлого запуска, если скриншоты те же. */
    private fun restoreSavedState() {
        val saved = ScreenStateStore.loadHome(stateRoot) ?: return
        if (screenshots.isEmpty() || saved.cards.isEmpty() || saved.screenshotIds != screenshots.map { it.id }) {
            ScreenStateStore.clearHome(stateRoot)
            return
        }
        val root = stateRoot
        val cards = saved.cards.map { c ->
            SharedScreenshotRecognizer.Card(
                sourceIds = c.sourceIds,
                multiFrame = c.multiFrame,
                item = c.item,
                iconBitmap = c.iconFile?.let { ScreenStateStore.loadIcon(root, it) },
                summary = c.summary,
                recognized = c.recognized,
            )
        }
        lastRecognizedCards = cards
        cardStates = MutableList(cards.size) { saved.cardStates.getOrElse(it) { ScreenStateStore.HomeCardState() } }
        pendingCardReviews = cardStates.map { it.review }
        renderRecognitionResults(cards)
        pendingCardReviews = emptyList()
        if (saved.advice.isNotEmpty()) {
            renderAdviceResults(saved.advice)
            renderDismantleWhy(saved.advice)
        }
    }

    private fun saveCardStates() {
        if (lastRecognizedCards.isEmpty()) return
        ScreenStateStore.saveHomeCardStates(stateRoot, screenshots.map { it.id }, cardStates)
    }

    override fun onResume() {
        super.onResume()
        if (!::api.isInitialized) return
        val local = when {
            !api.discover().found -> AquilumReadiness.NO_AQUILUM
            !api.hasAccessPermission() -> AquilumReadiness.NO_PERMISSION
            else -> null
        }
        if (local != null) {
            if (local != readiness) showReadiness(local)
        } else if (readiness == AquilumReadiness.NO_AQUILUM || readiness == AquilumReadiness.NO_PERMISSION) {
            readiness = AquilumReadiness.READY
            refreshReadiness()
            if (screenshots.isNotEmpty() && lastRecognizedCards.isNotEmpty()) startRecognition()
        }
        refreshExportAdviceLogButton()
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
                startRecognition()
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
            shareHint.visibility = View.GONE
            screenshotCount.text = getString(R.string.screenshots_empty)
            screenshotScroll.visibility = View.GONE
            screenshotActions.visibility = View.GONE
            return
        }
        shareHint.visibility = View.VISIBLE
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
                if (remaining.isEmpty()) {
                    cancelRun()
                    inboxViewModel.onSelectionCleared()
                    lastRecognizedCards = emptyList()
                    clearRecognitionResults()
                    clearAdviceResults()
                    ScreenStateStore.clearHome(stateRoot)
                }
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

    private fun cancelRun() {
        runGeneration++
        adviceJob?.cancel()
        adviceJob = null
        recognizing = false
        rerunAfterCurrent = false
        recognizeShare.isEnabled = screenshots.isNotEmpty()
    }

    /** Распознавание и следом совет. Новый импорт во время работы запускает повтор. */
    private fun startRecognition() {
        if (recognizing) {
            rerunAfterCurrent = true
            return
        }
        val items = screenshots.ifEmpty { SharedImageStore.list(requireContext()) }
        if (items.isEmpty()) {
            setStatus(getString(R.string.recognize_empty))
            return
        }
        cancelRun()
        val generation = runGeneration
        recognizing = true
        recognizeShare.isEnabled = false
        lastRecognizedCards = emptyList()
        cardStates = mutableListOf()
        clearRecognitionResults()
        clearAdviceResults()
        setStatus(getString(R.string.recognize_running))
        val appContext = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val result = coroutineScope {
                val snapshot = async(Dispatchers.IO) {
                    runCatching {
                        maybeSyncBefore(appContext)
                        if (api.discover().found && api.hasAccessPermission()) {
                            AdviceSnapshotLoader.reload(appContext, api)
                        }
                    }
                }
                val recognized = withContext(Dispatchers.Default) {
                    runCatching {
                        val recognizer = SharedScreenshotRecognizer.createDefault(appContext)
                        try {
                            val cards = recognizer.recognize(items)
                            enrichRecognitionCards(cards)
                        } finally {
                            recognizer.close()
                        }
                    }
                }
                snapshot.await()
                recognized
            }
            if (!isAdded) return@launch
            if (generation != runGeneration) {
                result.getOrNull()?.forEach { it.iconBitmap?.recycle() }
                return@launch
            }
            recognizing = false
            recognizeShare.isEnabled = screenshots.isNotEmpty()
            if (rerunAfterCurrent) {
                rerunAfterCurrent = false
                result.getOrNull()?.forEach { it.iconBitmap?.recycle() }
                startRecognition()
                return@launch
            }
            result.onSuccess { cards ->
                lastRecognizedCards = cards
                cardStates = MutableList(cards.size) { ScreenStateStore.HomeCardState() }
                renderRecognitionResults(cards)
                persistHome(cards, emptyList())
                if (cards.isEmpty()) {
                    setStatus(getString(R.string.recognition_none))
                    return@onSuccess
                }
                setStatus(getString(R.string.advice_running))
                evaluateAdviceForCards(cards)
            }.onFailure { error ->
                lastRecognizedCards = emptyList()
                clearRecognitionResults()
                clearAdviceResults()
                ScreenStateStore.clearHome(stateRoot)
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
        adviceJob?.cancel()
        readinessJob?.cancel()
        adviceJob = viewLifecycleOwner.lifecycleScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val snapshot = runCatching { AdviceSnapshotLoader.current(appContext, api) }.getOrNull()
                    val context = snapshot?.contextForAdvice(
                        AdvisorSettings.adviceProfileByClass(appContext),
                        AdvisorSettings.selectedCharacter(appContext).displayName,
                    ) ?: AdviceContext()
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
                    val stashPath = LigmarRepository.stashPathFromSettings(appContext)
                    val characterPaths = CharacterRole.entries.map {
                        AdvisorSettings.characterNotePath(appContext, it)
                    }
                    val state = AquilumReadinessProbe.check(api, characterPaths + stashPath)
                    AdviceRun(rows, context.characters.size, state)
                }
            }
            if (!isAdded) return@launch
            outcome.onSuccess { (rows, characterCount, state) ->
                renderAdviceResults(rows)
                renderDismantleWhy(rows)
                if (lastRecognizedCards.isNotEmpty()) persistHome(lastRecognizedCards, rows)
                refreshExportAdviceLogButton()
                showReadiness(state)
                if (state == AquilumReadiness.READY && characterCount == 0) {
                    setStatus(getString(R.string.state_no_characters))
                } else {
                    setStatus(null)
                }
            }.onFailure { error ->
                clearAdviceResults()
                AdviceRunLogStore.clear(requireContext().filesDir)
                if (lastRecognizedCards.isNotEmpty()) persistHome(lastRecognizedCards, emptyList())
                refreshExportAdviceLogButton()
                setStatus(getString(R.string.advice_failed, error.message ?: error.toString()))
            }
        }
    }

    /** Новое распознавание заменяет сохранённое прежнее. */
    private fun persistHome(cards: List<SharedScreenshotRecognizer.Card>, rows: List<Pair<ParsedItem, AdviceOutcome>>) {
        val root = stateRoot
        val ids = screenshots.map { it.id }
        val input = cards.map {
            ScreenStateStore.SavedCardInput(it.sourceIds, it.multiFrame, it.item, it.recognized, it.summary, it.iconBitmap)
        }
        val states = cardStates.toList()
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            runCatching { ScreenStateStore.saveHome(root, ids, input, rows, states) }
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
                summary = SharedScreenshotRecognizer.formatSummary(enrichment.item),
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
        for ((cardIndex, card) in cards.withIndex()) {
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
            row.findViewById<TextView>(R.id.resultWarning).visibility =
                if (SharedScreenshotRecognizer.isWeakRecognition(card.item)) View.VISIBLE else View.GONE
            val saveButton = row.findViewById<Button>(R.id.saveItem)
            val saveStatus = row.findViewById<TextView>(R.id.saveItemStatus)
            val writable = ItemNoteWriter.writableItem(card.recognized, card.item)
            val addButton = row.findViewById<Button>(R.id.addItemToInventory)
            val gear = InventoryWriter.isGear(writable) && InventoryWriter.isGear(card.item)
            val result = if (gear) InventoryResultBlock(inventoryResults, saveStatus) else null
            val showCardStatus: (String) -> Unit = { text ->
                result?.hideStatus()
                showSaveStatus(saveStatus, text)
            }
            saveButton.setOnClickListener { requestSaveItem(writable, bmp, showCardStatus) }
            if (result != null) {
                val reviewList = result.review
                addButton.visibility = View.VISIBLE
                fun remember(change: (ScreenStateStore.HomeCardState) -> ScreenStateStore.HomeCardState) {
                    if (cardIndex < cardStates.size) {
                        cardStates[cardIndex] = change(cardStates[cardIndex])
                        saveCardStates()
                    }
                }
                val host = object : InventoryFlow.Host {
                    override fun status(text: String) {
                        result.showStatus(text)
                        remember { it.copy(status = text.ifEmpty { null }) }
                    }

                    override fun review(review: StatsReview?) {
                        reviewList.removeAllViews()
                        remember { it.copy(review = review) }
                        if (review == null) {
                            result.showReview(false)
                            return
                        }
                        result.showReview(true)
                        val title = TextView(requireContext()).apply {
                            setText(R.string.inventory_review_note)
                            setTypeface(typeface, android.graphics.Typeface.BOLD)
                        }
                        val body = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
                        reviewList.addView(title)
                        reviewList.addView(body)
                        inventory.renderReview(body, review, this)
                    }

                    override fun written(outcome: InventoryWriter.Outcome) {
                        reviewList.removeAllViews()
                        result.showReview(false)
                        remember { it.copy(review = null) }
                        if (outcome.ok || outcome.done.isNotEmpty()) {
                            addButton.isEnabled = false
                            addButton.setText(R.string.inventory_added)
                            remember { it.copy(added = true) }
                        }
                    }
                }
                cardStates.getOrNull(cardIndex)?.let { saved ->
                    saved.status?.let { result.showStatus(it) }
                    if (saved.added) {
                        addButton.isEnabled = false
                        addButton.setText(R.string.inventory_added)
                    }
                    pendingCardReviews.getOrNull(cardIndex)?.let { host.review(it) }
                }
                addButton.setOnClickListener {
                    if (savingItem || saveDialog != null) return@setOnClickListener
                    if (adviceJob?.isActive == true) {
                        showCardStatus(getString(R.string.inventory_wait_advice))
                        return@setOnClickListener
                    }
                    // После восстановления экрана предмет совета — отдельный экземпляр с теми же полями.
                    val outcome = (lastAdvice.firstOrNull { it.first === card.item }
                        ?: lastAdvice.firstOrNull { it.first == card.item })?.second
                    val item = if (InventoryWriter.needsSlot(writable) && !InventoryWriter.needsSlot(card.item)) {
                        writable.copy(slot = card.item.slot, slotLabel = card.item.slotLabel)
                    } else {
                        writable
                    }
                    inventory.add(item, outcome, host, SharedItemImage.from(requireContext(), bmp), card.item)
                }
            }
            recognitionResults.addView(row)
        }
    }

    /** Только проверка базы. Запись начинается лишь по кнопке «Записать» в диалоге. */
    private fun requestSaveItem(item: ParsedItem, icon: Bitmap?, status: (String) -> Unit) {
        if (savingItem || saveDialog != null || inventory.busy) return
        if (!api.discover().found || !api.hasAccessPermission()) {
            status(getString(R.string.save_item_no_access))
            return
        }
        val workspace = AdvisorSettings.workspace(requireContext())
        val writer = ItemNoteWriter(
            { method, arguments -> api.call(method, arguments, workspace) },
            SharedItemImage.from(requireContext(), icon),
        )
        val generation = runGeneration
        savingItem = true
        status(getString(R.string.save_item_checking))
        viewLifecycleOwner.lifecycleScope.launch {
            val prepared = withContext(Dispatchers.IO) { runCatching { writer.prepare(item) } }
            savingItem = false
            if (!isAdded || generation != runGeneration) return@launch
            prepared.onSuccess { result ->
                when (result) {
                    is ItemNoteWriter.Preparation.Ready -> confirmSaveItem(writer, result.plan, status)
                    is ItemNoteWriter.Preparation.AlreadySaved ->
                        status(ItemSaveText.alreadySaved(result.path))
                    is ItemNoteWriter.Preparation.Refused -> status(result.message)
                }
            }.onFailure { error ->
                status(getString(R.string.save_item_failed, error.message ?: error.toString()))
            }
        }
    }

    private fun confirmSaveItem(writer: ItemNoteWriter, plan: ItemNoteWriter.Plan, status: (String) -> Unit) {
        var confirmed = false
        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(ItemSaveText.title(plan))
            .setMessage(ItemSaveText.message(plan))
            .setNegativeButton(R.string.save_item_cancel, null)
            .setPositiveButton(R.string.save_item_confirm) { _, _ ->
                confirmed = true
                writeItem(writer, plan, status)
            }
            .setOnDismissListener {
                saveDialog = null
                if (!confirmed && isAdded && view != null) {
                    status(getString(R.string.save_item_cancelled))
                }
            }
            .create()
        saveDialog = dialog
        dialog.show()
    }

    private fun writeItem(writer: ItemNoteWriter, plan: ItemNoteWriter.Plan, status: (String) -> Unit) {
        if (!isAdded || view == null || savingItem) return
        savingItem = true
        status(getString(R.string.save_item_writing))
        viewLifecycleOwner.lifecycleScope.launch {
            val outcome = withContext(Dispatchers.IO) { runCatching { writer.commit(plan) } }
            savingItem = false
            if (!isAdded) return@launch
            outcome.onSuccess { status(ItemSaveText.outcome(it)) }
                .onFailure { error ->
                    status(getString(R.string.save_item_failed, error.message ?: error.toString()))
                }
        }
    }

    private fun showSaveStatus(status: TextView, text: String) {
        status.text = text
        status.visibility = View.VISIBLE
    }

    private fun clearRecognitionResults() {
        saveDialog?.dismiss()
        saveDialog = null
        if (::inventory.isInitialized) inventory.destroy()
        recognitionResults.removeAllViews()
        inventoryResults.removeAllViews()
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
        lastAdvice = rows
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

    private fun inflatePlaceDecision(
        inflater: LayoutInflater,
        place: PlaceDecision,
        parent: ViewGroup,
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
        lastAdvice = emptyList()
        adviceResults.removeAllViews()
        adviceHeader.visibility = View.GONE
        adviceResults.visibility = View.GONE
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
        runGeneration++
        recognizing = false
        rerunAfterCurrent = false
        lastRecognizedCards = emptyList()
        clearRecognitionResults()
        clearAdviceResults()
        clearThumbBitmaps()
        super.onDestroyView()
    }

    private suspend fun maybeSyncBefore(appContext: android.content.Context) {
        if (!AdvisorSettings.syncBeforeAdvice(appContext)) return
        if (!api.discover().found || !api.hasAccessPermission()) return
        withContext(Dispatchers.IO) { api.syncNow(wait = true) }
    }

    private data class AdviceRun(
        val rows: List<Pair<ParsedItem, AdviceOutcome>>,
        val characterCount: Int,
        val readiness: AquilumReadiness,
    )

    private fun ensureReady() {
        if (!api.discover().found) {
            showReadiness(AquilumReadiness.NO_AQUILUM)
            return
        }
        if (!api.hasAccessPermission()) {
            showReadiness(AquilumReadiness.NO_PERMISSION)
            requestAccess.launch(AquilumApi.PERMISSION)
            return
        }
        refreshReadiness()
    }

    private fun refreshReadiness() {
        val appContext = requireContext().applicationContext
        readinessJob?.cancel()
        readinessJob = viewLifecycleOwner.lifecycleScope.launch {
            val state = withContext(Dispatchers.IO) {
                val notes = CharacterRole.entries.map { AdvisorSettings.characterNotePath(appContext, it) } +
                    LigmarRepository.stashPathFromSettings(appContext)
                runCatching { AquilumReadinessProbe.check(api, notes) }
                    .getOrDefault(AquilumReadiness.UNAVAILABLE)
            }
            if (!isAdded) return@launch
            showReadiness(state)
        }
    }

    private fun showReadiness(state: AquilumReadiness) {
        readiness = state
        val textRes = when (state) {
            AquilumReadiness.READY -> null
            AquilumReadiness.NO_AQUILUM -> R.string.state_no_aquilum
            AquilumReadiness.NO_PERMISSION -> R.string.state_no_permission
            AquilumReadiness.ACCESS_DISABLED -> R.string.state_access_disabled
            AquilumReadiness.EMPTY_LIGMAR -> R.string.state_empty_ligmar
            AquilumReadiness.INDEXING -> R.string.state_indexing
            AquilumReadiness.UNAVAILABLE -> R.string.state_unavailable
        }
        if (textRes == null) {
            aquilumBanner.visibility = View.GONE
            return
        }
        aquilumBanner.visibility = View.VISIBLE
        aquilumBannerText.setText(textRes)
        aquilumBannerAction.visibility = View.VISIBLE
        aquilumBannerAction.setText(
            if (state == AquilumReadiness.NO_PERMISSION) R.string.action_grant_access else R.string.action_recheck,
        )
    }

    private fun onReadinessAction() {
        if (readiness == AquilumReadiness.NO_PERMISSION && api.discover().found && !api.hasAccessPermission()) {
            requestAccess.launch(AquilumApi.PERMISSION)
            return
        }
        if (screenshots.isNotEmpty() && lastRecognizedCards.isNotEmpty()) {
            startRecognition()
        } else {
            refreshReadiness()
        }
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
