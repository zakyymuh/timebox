package dev.zakyymuh.timebox.ui.collection

import android.os.Build
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import dev.zakyymuh.timebox.ServiceLocator

/**
 * Hold still on a photo and [onHold] gets true; letting go gives false. A tap, a scroll, a
 * swipe or a second finger is left alone. While held, every touch is eaten, so letting go
 * does not also tap whatever the photo sits in.
 */
internal suspend fun PointerInputScope.detectHold(onHold: (Boolean) -> Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val slop = viewConfiguration.touchSlop
        val letGo = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            var gone = false
            while (!gone) {
                val event = awaitPointerEvent()
                val finger = event.changes.firstOrNull { it.id == down.id }
                gone = finger == null || !finger.pressed || finger.isConsumed ||
                    (finger.position - down.position).getDistance() > slop ||
                    event.changes.count { it.pressed } > 1
            }
            true
        }
        if (letGo != null) return@awaitEachGesture
        onHold(true)
        try {
            do {
                val event = awaitPointerEvent()
                event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
        } finally {
            onHold(false)
        }
    }
}

private val greyscale = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

/**
 * [photo] large over a dimmed, blurred screen, the whole picture, while it is held. It
 * takes no touches: the finger that holds it is still on the photo underneath.
 */
@Composable
internal fun PeekDialog(photo: String, wished: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(null, photo) {
        value = ServiceLocator.photoStore(context).load(photo, 1080)?.asImageBitmap()
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.apply {
                addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                setDimAmount(0.55f)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                    attributes = attributes.apply { blurBehindRadius = 60 }
                }
            }
        }
        val grow = remember { Animatable(0.85f) }
        LaunchedEffect(Unit) { grow.animateTo(1f, spring(dampingRatio = 0.65f, stiffness = 500f)) }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val image = bitmap
            if (image != null) {
                Image(
                    bitmap = image,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    colorFilter = if (wished) greyscale else null,
                    modifier = Modifier
                        .padding(16.dp)
                        .fillMaxWidth()
                        .aspectRatio(image.width.toFloat() / image.height)
                        .graphicsLayer {
                            scaleX = grow.value
                            scaleY = grow.value
                            alpha = ((grow.value - 0.85f) / 0.15f).coerceIn(0f, 1f)
                        }
                        .clip(RoundedCornerShape(24.dp)),
                )
            }
        }
    }
}
