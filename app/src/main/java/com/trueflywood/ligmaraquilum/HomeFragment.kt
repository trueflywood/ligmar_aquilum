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
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import com.trueflywood.ligmaraquilum.ligmar.LigmarRepository
import com.trueflywood.ligmaraquilum.ligmar.advice.Advice
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceContext
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceOutcome
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceService
import com.trueflywood.ligmaraquilum.ligmar.advice.AdviceTrigger
import com.trueflywood.ligmaraquilum.ligmar.advice.PlaceDecision
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import com.trueflywood.ligmaraquilum.ligmar.vision.SharedScreenshotRecognizer
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

class HomeFragment : Fragment() {
    private lateinit var api: AquilumApi
    private lateinit var output: TextView
    private lateinit var query: EditText
    private lateinit var notePath: EditText
    private lateinit var heading: EditText
    private lateinit var characterSpinner: Spinner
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

    private val inboxViewModel: ScreenshotInboxViewModel by viewModels()

    private var screenshots: List<SharedImageStore.Item> = emptyList()
    private var pendingShareIntent: Intent? = null
    private var suppressCharacterCallback = false
    private var recognizing = false
    private val iconBitmaps = ArrayList<Bitmap>()
    private val thumbBitmaps = ArrayList<Bitmap>()
    private val adviceService = AdviceService()

    private val requestAccess = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!isAdded) return@registerForActivityResult
        if (granted) {
            output.text = getString(R.string.permission_why) + "\n\nРазрешение выдано."
            refreshStatus(explain = true)
        } else {
            output.text = "Разрешение ACCESS_API отклонено.\n\n${getString(R.string.permission_why)}"
        }
    }

    private val pickImages = registerForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(),
    ) { uris ->
        if (!isAdded) return@registerForActivityResult
        if (uris.isEmpty()) {
            output.text = getString(R.string.pick_cancelled)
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
        query = view.findViewById(R.id.query)
        notePath = view.findViewById(R.id.notePath)
        heading = view.findViewById(R.id.heading)
        characterSpinner = view.findViewById(R.id.characterSpinner)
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

        bindCharacterSpinner()

        view.findViewById<Button>(R.id.check).setOnClickListener {
            ensureReadyThen { refreshStatus(explain = true) }
        }
        view.findViewById<Button>(R.id.listLigmar).setOnClickListener {
            ensureReadyThen { listLigmarNotes() }
        }
        view.findViewById<Button>(R.id.readNote).setOnClickListener {
            ensureReadyThen { readSelectedNote() }
        }
        view.findViewById<Button>(R.id.syncNow).setOnClickListener {
            ensureReadyThen { runCall("sync_now") { api.syncNow(wait = true) } }
        }
        view.findViewById<Button>(R.id.listTools).setOnClickListener {
            ensureReadyThen { runCall("list_tools") { api.listTools() } }
        }
        view.findViewById<Button>(R.id.syncStatus).setOnClickListener {
            ensureReadyThen { runCall("sync_status") { api.syncStatus() } }
        }
        view.findViewById<Button>(R.id.search).setOnClickListener {
            val text = query.text?.toString()?.trim().orEmpty()
            if (text.isEmpty()) {
                output.text = "Введите запрос для search_notes"
                return@setOnClickListener
            }
            ensureReadyThen { runCall("search_notes") { api.searchNotes(text) } }
        }
        clearShare.setOnClickListener {
            SharedImageStore.clear(requireContext())
            inboxViewModel.onSelectionCleared()
            clearRecognitionResults()
            clearAdviceResults()
            renderScreenshots(emptyList())
            output.text = getString(R.string.screenshots_cleared)
        }
        recognizeShare.setOnClickListener { recognizeScreenshots() }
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
            ensureReadyThen { refreshStatus(explain = true) }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!::characterSpinner.isInitialized) return
        val selected = AdvisorSettings.selectedCharacter(requireContext())
        suppressCharacterCallback = true
        characterSpinner.setSelection(CharacterRole.entries.indexOf(selected))
        suppressCharacterCallback = false
        applyCharacterNote(selected)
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
            output.text = getString(R.string.share_failed)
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
        output.text = if (fromGallery) {
            getString(R.string.pick_importing, uris.size)
        } else {
            "Сохраняю скриншоты (${uris.size})…"
        }
        viewLifecycleOwner.lifecycleScope.launch {
            val imported = withContext(Dispatchers.IO) {
                runCatching { SharedImageStore.importAll(requireContext(), uris) }
            }
            if (!isAdded) return@launch
            imported.onSuccess { items ->
                renderScreenshots(items)
                output.text = "${getString(R.string.share_received)}: +${uris.size}\n" +
                    "Всего в приложении: ${items.size}"
            }.onFailure { error ->
                val failLabel = if (fromGallery) {
                    getString(R.string.pick_from_gallery)
                } else {
                    getString(R.string.share_failed)
                }
                output.text = "$failLabel\n${error.message ?: error}"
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
                output.text = getString(R.string.screenshot_removed)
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
            output.text = getString(R.string.recognize_empty)
            return
        }
        recognizing = true
        recognizeShare.isEnabled = false
        clearAdviceResults()
        output.text = getString(R.string.recognize_running)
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
                renderRecognitionResults(cards)
                val matched = cards.count { it.item.aquilumNotePath != null }
                output.text = buildString {
                    append(getString(R.string.recognize_done, cards.size))
                    if (matched > 0) {
                        append("\nAquilum: сопоставлено $matched из ${cards.size}")
                    }
                    append('\n')
                    append(getString(R.string.advice_running))
                }
                evaluateAdviceForCards(cards)
            }.onFailure { error ->
                clearRecognitionResults()
                clearAdviceResults()
                output.text = getString(
                    R.string.recognize_failed,
                    error.message ?: error.toString(),
                )
            }
        }
    }

    /**
     * После распознавания: загрузка персонажей/тайника/библиотеки и [AdviceService].
     * Ошибки Aquilum не роняют OCR — показываем пустой/частичный совет.
     */
    private fun evaluateAdviceForCards(cards: List<SharedScreenshotRecognizer.Card>) {
        val appContext = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    maybeSyncBefore()
                    val repo = LigmarRepository(api)
                    val stashPath = LigmarRepository.stashPathFromSettings(appContext)
                    val ctxResult = if (api.hasAccessPermission()) {
                        repo.loadAdviceContext(stashPath)
                    } else {
                        LigmarRepository.Result(
                            value = AdviceContext(),
                            error = "Нет ACCESS_API",
                        )
                    }
                    val baseCtx = ctxResult.value ?: AdviceContext()
                    val context = baseCtx.copy(
                        profileByClass = AdvisorSettings.adviceProfileByClass(appContext),
                    )
                    val rows = ArrayList<Pair<ParsedItem, AdviceOutcome>>()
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
                    }
                    Triple(rows, context.characters.size, ctxResult.error)
                }
            }
            if (!isAdded) return@launch
            outcome.onSuccess { (rows, characterCount, ctxError) ->
                val flat = rows.flatMap { it.second.advice }
                renderAdviceResults(flat)
                renderPlaceDecisions(rows)
                renderDismantleWhy(rows)
                output.text = buildString {
                    append(getString(R.string.recognize_done, cards.size))
                    val matched = cards.count { it.item.aquilumNotePath != null }
                    if (matched > 0) {
                        append("\nAquilum: сопоставлено $matched из ${cards.size}")
                    }
                    append("\nСовет: ${flat.size} вердикт(ов)")
                    append(" (персонажей в контексте: $characterCount)")
                    val placeCount = rows.sumOf { it.second.placeDecisions.size }
                    if (placeCount > 0) {
                        append("\nАудит мест: $placeCount блок(ов)")
                    }
                    val dismantleCount = rows.count { it.second.dismantleWhy != null }
                    if (dismantleCount > 0) {
                        append("\nПочему разобрать: $dismantleCount")
                    }
                    if (!ctxError.isNullOrBlank() && characterCount == 0) {
                        append("\nКонтекст: $ctxError")
                    }
                }
            }.onFailure { error ->
                clearAdviceResults()
                output.text = getString(R.string.advice_failed, error.message ?: error.toString())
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

    private fun renderAdviceResults(advice: List<Advice>) {
        if (!::adviceResults.isInitialized) return
        adviceResults.removeAllViews()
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
        for (row in advice) {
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
            adviceResults.addView(view)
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
    }

    override fun onDestroyView() {
        clearRecognitionResults()
        clearAdviceResults()
        clearThumbBitmaps()
        super.onDestroyView()
    }

    private fun listLigmarNotes() {
        output.text = "list_notes «${AquilumApi.LIGMAR_FOLDER}»…"
        viewLifecycleOwner.lifecycleScope.launch {
            maybeSyncBefore()
            val response = withContext(Dispatchers.IO) {
                api.listNotes(folder = AquilumApi.LIGMAR_FOLDER, limit = 200)
            }
            if (!isAdded) return@launch
            if (!response.ok) {
                output.text = format("list_notes", response)
                return@launch
            }
            val paths = api.parseNotePaths(response)
            val total = (response.result as? JSONObject)?.optInt("total", paths.size) ?: paths.size
            output.text = NoteDisplay.formatNoteList(paths, "Папка «${AquilumApi.LIGMAR_FOLDER}»: $total")
            paths.firstOrNull { it.contains("Персонажи") && it.endsWith(".md") }?.let { sample ->
                notePath.setText(sample)
                AdvisorSettings.setNotePath(requireContext(), sample)
            }
        }
    }

    private fun readSelectedNote() {
        val path = notePath.text?.toString()?.trim().orEmpty()
        if (path.isEmpty()) {
            output.text = "Укажите путь заметки или выберите персонажа в Настройках"
            return
        }
        AdvisorSettings.setNotePath(requireContext(), path)
        val section = heading.text?.toString()?.trim().orEmpty().ifBlank { null }
        output.text = "Читаю $path…"
        viewLifecycleOwner.lifecycleScope.launch {
            maybeSyncBefore()
            val response = withContext(Dispatchers.IO) {
                api.readNote(note = path, heading = section)
            }
            if (!isAdded) return@launch
            output.text = if (response.ok) {
                NoteDisplay.formatRead(response)
            } else {
                format("read_note", response)
            }
        }
    }

    private suspend fun maybeSyncBefore() {
        if (!AdvisorSettings.syncBeforeAdvice(requireContext())) return
        withContext(Dispatchers.IO) { api.syncNow(wait = true) }
    }

    private fun bindCharacterSpinner() {
        val labels = CharacterRole.entries.map { it.displayName }
        characterSpinner.adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            labels,
        )
        characterSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, position: Int, id: Long) {
                if (suppressCharacterCallback) return
                val role = CharacterRole.fromIndex(position)
                AdvisorSettings.setSelectedCharacter(requireContext(), role)
                applyCharacterNote(role)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        val selected = AdvisorSettings.selectedCharacter(requireContext())
        suppressCharacterCallback = true
        characterSpinner.setSelection(CharacterRole.entries.indexOf(selected))
        suppressCharacterCallback = false
        applyCharacterNote(selected)
    }

    private fun applyCharacterNote(role: CharacterRole) {
        val path = AdvisorSettings.characterNotePath(requireContext(), role)
        notePath.setText(path)
        AdvisorSettings.setNotePath(requireContext(), path)
    }

    private fun ensureReadyThen(block: () -> Unit) {
        val discovery = api.discover()
        if (!discovery.found) {
            output.text = "Aquilum не найден.\n" +
                "Установите сборку с External API и откройте её хотя бы раз.\n" +
                getString(R.string.permission_why)
            return
        }
        if (!api.hasAccessPermission()) {
            output.text = "${getString(R.string.permission_why)}\n\nЗапрашиваю диалог Android…"
            requestAccess.launch(AquilumApi.PERMISSION)
            return
        }
        block()
    }

    private fun refreshStatus(explain: Boolean = false) {
        if (!explain) return
        val discovery = api.discover()
        output.text = if (discovery.found) {
            "Aquilum найден.\n" +
                "package=${discovery.packageName}\n" +
                "api_version=${discovery.apiVersion ?: "?"}\n\n" +
                "${getString(R.string.permission_why)}\n\n" +
                "База, синхронизация и заметки ролей — в Настройках.\n" +
                "На Главной выберите Маг/Воин/… — подставится выбранная заметка.\n" +
                "Дальше: «Список Ligmar» → «Читать заметку»."
        } else {
            "Aquilum не найден.\nУстановите сборку с External API."
        }
    }

    private fun runCall(title: String, block: () -> AquilumApi.Response) {
        output.text = "Вызов $title…"
        viewLifecycleOwner.lifecycleScope.launch {
            val response = withContext(Dispatchers.IO) { block() }
            if (!isAdded) return@launch
            output.text = format(title, response)
        }
    }

    private fun format(title: String, response: AquilumApi.Response): String {
        val body = when {
            !response.error.isNullOrBlank() && !response.ok -> response.error
            response.json.isNotBlank() -> pretty(response.json)
            else -> "(пустой ответ)"
        }
        return "$title → ok=${response.ok}\n\n$body"
    }

    private fun pretty(raw: String): String = try {
        JSONObject(raw).toString(2)
    } catch (_: Exception) {
        raw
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
