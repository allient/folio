package com.allient.folio

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.SurfaceTexture
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewConfiguration
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.SeekBar
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import java.io.File
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Whether a picture of a note can be played: a video with its file, a YouTube video, or a moving picture. */
internal val InkImage.plays: Boolean get() = video.isNotEmpty() || link.isNotEmpty() || (Build.VERSION.SDK_INT >= 28 && path.endsWith(".gif", ignoreCase = true))

/**
 * Videos and moving pictures of a page (issue #60). On the page each is a still picture, as in exports and older versions, with a
 * round sign that plays it where it stands; the pen can go on writing around it. One plays at a time, and never by itself.
 */
internal class NoteVideo(private val page: FrameLayout) {
    private val density = page.resources.displayMetrics.density
    private val hold = TapHold(page, patience = 250)
    private val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99000000.toInt() }
    private val sign = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val path = Path()
    private var box: VideoBox? = null
    private var playing: InkImage? = null
    private var touched = false
    val playingId: String? get() = playing?.id
    /** What could not be played, as a message for the person. */
    var onProblem: (Int) -> Unit = {}

    private fun radius(image: InkImage, width: Int, height: Int, zoom: Float) = minOf(28f * density / zoom, minOf(image.width * width, image.height * height) * .32f)

    /** On a canvas already moved and zoomed to the page. */
    fun draw(canvas: Canvas, images: List<InkImage>, width: Int, height: Int, zoom: Float) {
        for (image in images) if (image.plays && image.id != playingId) {
            val x = (image.x + image.width / 2f) * width; val y = (image.y + image.height / 2f) * height; val r = radius(image, width, height, zoom)
            canvas.drawCircle(x, y, r, disc)
            path.rewind(); path.moveTo(x - r * .28f, y - r * .42f); path.lineTo(x + r * .46f, y); path.lineTo(x - r * .28f, y + r * .42f); path.close(); canvas.drawPath(path, sign)
        }
    }

    fun at(x: Float, y: Float, images: List<InkImage>, width: Int, height: Int, zoom: Float): String? = images.lastOrNull { image ->
        image.plays && image.id != playingId && hypot((image.x + image.width / 2f - x) * width, (image.y + image.height / 2f - y) * height) <= maxOf(radius(image, width, height, zoom), minOf(24f * density / zoom, image.width * width / 2f))
    }?.id

    fun touch(event: MotionEvent, hit: () -> String?, onTap: (String) -> Unit) = hold.touch(event, hit, onTap)

    /** Whether a touch is on what is playing, which then gets all of it. */
    fun takes(event: MotionEvent): Boolean {
        val view = box ?: return false
        if (event.actionMasked == MotionEvent.ACTION_DOWN) { val at = floatArrayOf(event.x - view.left, event.y - view.top); Matrix().also { if (view.matrix.invert(it)) it.mapPoints(at) }; touched = view.has(at[0], at[1]) }
        return touched
    }

    /** [room] is how much of the view is above the picture, in pixels. */
    fun play(image: InkImage, width: Int, height: Int, zoom: Float, room: Float) {
        stop()
        val wide = (image.width * width * zoom).toInt().coerceIn(1, 4096); val tall = (image.height * height * zoom).toInt().coerceIn(1, 4096)
        val view = try { VideoBox(page.context, image, room < 44 * density, ::stop) { stop(); onProblem(R.string.video_cannot_play) } }
        // No WebView, a broken file: nothing of the note is at stake.
        catch (error: Exception) { AppAnalytics.recordFailure(error, "video_play"); onProblem(R.string.video_cannot_play); return }
        playing = image; box = view; page.addView(view, FrameLayout.LayoutParams(wide, tall + view.strip)); page.invalidate()
    }

    fun stop() { val view = box ?: return; box = null; playing = null; touched = false; view.end(); page.removeView(view); page.invalidate() }
    fun pause() { box?.pause() }

    /** Keeps what plays over its picture while the page moves and zooms; ends it when the picture is gone. */
    fun follow(images: List<InkImage>, panX: Float, panY: Float, width: Int, height: Int, zoom: Float) {
        val view = box ?: return; val image = images.firstOrNull { it.id == playingId }
        if (image == null) { page.post { if (playing != null && playing?.id == playingId) stop() }; return }
        playing = image
        val params = view.layoutParams; view.pivotX = 0f; view.pivotY = 0f
        val x = panX + image.x * width * zoom; val y = panY + image.y * height * zoom; val w = image.width * width * zoom; val h = image.height * height * zoom
        val turn = Math.toRadians(image.rotation.toDouble()); val dx = -w / 2 * cos(turn) + h / 2 * sin(turn); val dy = -w / 2 * sin(turn) - h / 2 * cos(turn)
        view.rotation = image.rotation; view.scaleX = w / params.width; view.scaleY = h / (params.height - view.strip)
        val above = if (view.under) 0f else view.strip * view.scaleY
        view.translationX = (x + w / 2 + dx + above * sin(turn)).toFloat(); view.translationY = (y + h / 2 + dy - above * cos(turn)).toFloat()
    }
}

/** What plays [image], with a cross to end it. */
@SuppressLint("ClickableViewAccessibility", "ViewConstructor")
internal class VideoBox(context: Context, image: InkImage, val under: Boolean, private val onClose: () -> Unit, private val onProblem: () -> Unit) : FrameLayout(context) {
    private val density = resources.displayMetrics.density
    /** YouTube's player keeps all of its picture, so the cross stands beside it: in a strip above, or [under] it at the top of the page. */
    val strip = if (image.link.isNotEmpty()) (44 * density).toInt() else 0
    private var player: MediaPlayer? = null
    private var web: WebView? = null
    private var moving: android.graphics.drawable.Animatable? = null
    private var surface: Surface? = null
    private var ready = false
    private var ended = false
    private val play = symbol("M8 5 V19 L19 12 Z", R.string.video_play) { toggle() }
    private val bar = SeekBar(context)
    private val tick = object : Runnable { override fun run() { player?.takeIf { ready }?.let { bar.progress = it.currentPosition }; postDelayed(this, 250) } }

    init {
        if (strip == 0) { setBackgroundColor(Color.BLACK); isClickable = true }
        when {
            image.link.isNotEmpty() -> youtube(checkNotNull(VideoLink.of(image.link)) { "Not a video address" })
            image.video.isNotEmpty() -> file(File(image.video))
            Build.VERSION.SDK_INT >= 28 -> moving(File(image.path))
        }
        addView(symbol("M6 6 L18 18 M18 6 L6 18", R.string.video_close) { onClose() }.apply { tag = "video-close" }, LayoutParams((40 * density).toInt(), (40 * density).toInt(), (if (strip > 0 && under) Gravity.BOTTOM else Gravity.TOP) or Gravity.END).apply { if (strip == 0) setMargins(0, (4 * density).toInt(), (4 * density).toInt(), 0) })
    }

    /** Whether a touch at ([x], [y]) is for it: not in the empty part of the strip, where the page is. */
    fun has(x: Float, y: Float): Boolean {
        if (x !in 0f..width.toFloat() || y !in 0f..height.toFloat()) return false
        val beside = if (under) y > height - strip else y < strip
        return !beside || x >= width - 44 * density
    }

    /** A GIF is opened away from the main thread: a big one takes a moment. */
    @androidx.annotation.RequiresApi(28)
    private fun moving(source: File) {
        Thread {
            val picture = try { ImageDecoder.decodeDrawable(ImageDecoder.createSource(source)) { decoder, info, _ -> val most = maxOf(info.size.width, info.size.height); if (most > 1280) decoder.setTargetSampleSize((most + 1279) / 1280) } }
                catch (error: java.io.IOException) { AppAnalytics.recordFailure(error, "gif_open"); null }
                catch (error: OutOfMemoryError) { AppAnalytics.recordFailure(error, "gif_open"); null }
            post { if (!ended) { if (picture == null) onProblem() else show(picture) } }
        }.start()
    }

    @androidx.annotation.RequiresApi(28)
    private fun show(picture: android.graphics.drawable.Drawable) {
        addView(ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_XY; setImageDrawable(picture) }, 0, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        // One that doesn't move is only a picture: it stays until the cross.
        moving = (picture as? AnimatedImageDrawable)?.apply { repeatCount = AnimatedImageDrawable.REPEAT_INFINITE; start() }
        setOnClickListener { moving?.let { if (it.isRunning) it.stop() else it.start() } }
    }

    private fun file(source: File) {
        check(source.isFile) { "The video's file is missing" }
        addView(TextureView(context).apply {
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) { surface = Surface(texture); start(source) }
                override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
                override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean { player?.setSurface(null); surface?.release(); surface = null; return true }
                override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
            }
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(play.apply { visibility = GONE; tag = "video-play" }, LayoutParams((56 * density).toInt(), (56 * density).toInt(), Gravity.CENTER))
        addView(bar.apply {
            contentDescription = context.getString(R.string.video_position); progressTintList = android.content.res.ColorStateList.valueOf(Color.WHITE); thumbTintList = progressTintList; setBackgroundColor(0x66000000)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, at: Int, byHand: Boolean) { if (byHand && ready) if (Build.VERSION.SDK_INT >= 26) player?.seekTo(at.toLong(), MediaPlayer.SEEK_CLOSEST) else player?.seekTo(at) }
                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
        }, LayoutParams(LayoutParams.MATCH_PARENT, (36 * density).toInt(), Gravity.BOTTOM))
        setOnClickListener { toggle() }
    }

    private fun start(source: File) {
        if (player != null) { player?.setSurface(surface); return }
        player = MediaPlayer().also { media ->
            media.setOnPreparedListener { ready = true; bar.max = it.duration.coerceAtLeast(1); it.start(); showState(); post(tick) }
            media.setOnCompletionListener { showState() }
            media.setOnErrorListener { _, _, _ -> ready = false; post { onProblem() }; true }
            try { source.inputStream().use { media.setDataSource(it.fd) }; media.setSurface(surface); media.prepareAsync() }
            catch (error: java.io.IOException) { AppAnalytics.recordFailure(error, "video_open"); post { onProblem() } }
        }
    }

    private fun toggle() { val media = player?.takeIf { ready } ?: return; if (media.isPlaying) media.pause() else media.start(); showState() }
    private fun showState() { val on = player?.isPlaying == true; play.visibility = if (on) GONE else VISIBLE; bar.visibility = if (on) GONE else VISIBLE; keepScreenOn = on }
    fun pause() { if (ready && player?.isPlaying == true) { player?.pause(); showState() }; moving?.stop(); web?.onPause() }
    fun end() { ended = true; removeCallbacks(tick); ready = false; player?.release(); player = null; moving?.stop(); web?.let { it.stopLoading(); it.destroy() }; web = null }
    override fun onWindowVisibilityChanged(visibility: Int) { super.onWindowVisibilityChanged(visibility); if (visibility == VISIBLE) web?.onResume() else pause() }

    /**
     * YouTube's player, which is not trusted: as in the mini browser ([NoteWebView]) it gets no file, no bridge, no permission and a
     * profile of its own, and it can go to no other page. The address names the app, which YouTube asks of every player in an app.
     */
    @SuppressLint("SetJavaScriptEnabled")
    private fun youtube(video: VideoLink) {
        val view = WebView(context); web = view
        if (NoteWebView.ownProfile) { ProfileStore.getInstance().getOrCreateProfile(NoteWebView.PROFILE); WebViewCompat.setProfile(view, NoteWebView.PROFILE) }
        with(view.settings) {
            javaScriptEnabled = true; domStorageEnabled = true; allowFileAccess = false; allowContentAccess = false; mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            @Suppress("DEPRECATION") run { allowFileAccessFromFileURLs = false; allowUniversalAccessFromFileURLs = false }
            setSupportMultipleWindows(false); setGeolocationEnabled(false); if (Build.VERSION.SDK_INT >= 26) safeBrowsingEnabled = true
            // The person has just tapped the sign that plays it.
            mediaPlaybackRequiresUserGesture = false
        }
        view.setBackgroundColor(Color.BLACK)
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.isForMainFrame
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean { post { onProblem() }; return true }
        }
        view.webChromeClient = object : WebChromeClient() { override fun onPermissionRequest(request: PermissionRequest) = request.deny() }
        view.setDownloadListener { _, _, _, _, _ -> }
        addView(view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply { setMargins(0, if (under) 0 else strip, 0, if (under) strip else 0) })
        view.loadUrl(video.player, mapOf("Referer" to "https://com.allient.folio"))
    }

    private fun symbol(data: String, label: Int, onTap: () -> Unit) = object : View(context) {
        private val shape = androidx.core.graphics.PathParser.createPathFromPathData(data)
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeWidth = 2f; strokeCap = Paint.Cap.ROUND; style = if (data.endsWith("Z")) Paint.Style.FILL else Paint.Style.STROKE }
        override fun onDraw(canvas: Canvas) { val scale = minOf(width, height) * .56f / 24f; canvas.translate(width / 2f - 12 * scale, height / 2f - 12 * scale); canvas.scale(scale, scale); canvas.drawPath(shape, line) }
    }.apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x99000000.toInt()) }; contentDescription = context.getString(label); setOnClickListener { onTap() } }
}

/** The two ways to add a video: the link of a YouTube video, or a file. */
@Composable
internal fun AddVideo(typed: String, onType: (String) -> Unit, onLink: (VideoLink) -> Unit, onFile: () -> Unit) {
    val video = VideoLink.of(typed)
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        OutlinedTextField(typed, onType, Modifier.fillMaxWidth().testTag("video-link"), label = { Text(stringResource(R.string.video_link)) }, singleLine = true, shape = RoundedCornerShape(12.dp),
            isError = typed.trim().length > 12 && video == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { video?.let(onLink) })
        Button({ video?.let(onLink) }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("video-add"), enabled = video != null, shape = RoundedCornerShape(12.dp)) { Text(stringResource(R.string.video_add)) }
        OutlinedButton(onFile, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("video-file"), shape = RoundedCornerShape(12.dp)) { Text(stringResource(R.string.video_from_device)) }
    }
}

/** The still picture of a video. */
internal object VideoPicture {
    private const val SIDE = 1280

    /** A picture from the start of the video [file], the right way up, or null when it is no video Android can open. Blocking. */
    fun of(file: File): Bitmap? {
        val reader = MediaMetadataRetriever()
        return try {
            reader.setDataSource(file.absolutePath)
            if (reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) != "yes") return null
            // The very first picture is often black.
            val long = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L; val at = minOf(1_000_000L, long * 1000 / 4)
            val picture = (if (Build.VERSION.SDK_INT >= 27) reader.getScaledFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, SIDE, SIDE) else reader.getFrameAtTime(at)) ?: return null
            val scale = SIDE.toFloat() / maxOf(picture.width, picture.height); if (scale >= 1f) picture else Bitmap.createScaledBitmap(picture, (picture.width * scale).toInt().coerceAtLeast(1), (picture.height * scale).toInt().coerceAtLeast(1), true)
        } catch (error: RuntimeException) { AppAnalytics.recordFailure(error, "video_picture"); null } finally { runCatching { reader.release() } }
    }

    /** YouTube's own picture of the video without its black bands, or a dark one when there is no internet. */
    fun wide(picture: Bitmap?): Bitmap {
        if (picture == null) return Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF2A3431.toInt()) }
        val tall = picture.width * 9 / 16; return if (picture.height <= tall) picture else Bitmap.createBitmap(picture, 0, (picture.height - tall) / 2, picture.width, tall)
    }
}
