package com.example.ui.components

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.BuildConfig
import com.example.R
import com.example.data.remote.ShareMethod
import com.example.ui.theme.AppSemanticColors
import com.example.ui.theme.BrandAmber
import com.example.ui.theme.BrandEmerald
import com.example.ui.theme.BrandEmeraldDark
import com.example.ui.theme.BrandIndigo
import com.example.ui.theme.LocalIsDarkTheme
import com.example.util.AppShareHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

private data class SparkleParticle(
    val xFraction: Float,
    val baseY: Float,
    val speed: Float,
    val radiusDp: Float,
    val color: Color,
    val phase: Float
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareAppBottomSheet(
    shareUrl: String,
    onDismiss: () -> Unit,
    onShareLogged: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isDark = LocalIsDarkTheme.current
    val isPreview = LocalInspectionMode.current

    var isPreparingApk by remember { mutableStateOf(false) }
    var justCopied by remember { mutableStateOf(false) }
    var burstActive by remember { mutableStateOf(false) }

    val effectiveUrl = shareUrl.trim().ifBlank { AppShareHelper.DEFAULT_SHARE_URL }

    // Entrance spring for the 3D character card
    val mascotScale = remember { Animatable(0.72f) }
    val mascotTilt = remember { Animatable(-8f) }
    LaunchedEffect(Unit) {
        launch {
            mascotScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessLow
                )
            )
        }
        launch {
            mascotTilt.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessLow
                )
            )
        }
    }

    val infinite = rememberInfiniteTransition(label = "shareMascot")
    val floatY by infinite.animateFloat(
        initialValue = -7f,
        targetValue = 7f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "floatY"
    )
    val gentleRotate by infinite.animateFloat(
        initialValue = -2.2f,
        targetValue = 2.2f,
        animationSpec = infiniteRepeatable(
            animation = tween(3100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "gentleRotate"
    )
    val particlePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(4200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "particlePhase"
    )
    val glowPulse by infinite.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glowPulse"
    )

    val particles = remember {
        listOf(
            SparkleParticle(0.10f, 0.90f, 1.0f, 5f, BrandIndigo, 0.1f),
            SparkleParticle(0.22f, 0.80f, 1.3f, 4f, BrandEmerald, 0.4f),
            SparkleParticle(0.36f, 0.95f, 0.9f, 6f, BrandAmber, 0.7f),
            SparkleParticle(0.64f, 0.92f, 1.2f, 5f, Color(0xFFEC4899), 0.2f),
            SparkleParticle(0.78f, 0.85f, 1.1f, 4.5f, BrandEmerald, 0.55f),
            SparkleParticle(0.90f, 0.88f, 0.85f, 6f, BrandIndigo, 0.85f),
            SparkleParticle(0.16f, 0.55f, 1.0f, 3.5f, BrandAmber, 0.3f),
            SparkleParticle(0.84f, 0.52f, 1.15f, 3.5f, Color(0xFF38BDF8), 0.65f)
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp)
                .padding(bottom = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = BrandIndigo.copy(alpha = 0.12f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = null,
                            tint = AppSemanticColors.indigoText,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "SHARE APP • v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = AppSemanticColors.indigoText
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("share_sheet_close_btn")
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close share sheet")
                }
            }

            // Animated 3D Mascot Stage with Rising Confetti Sparkles
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(
                        Brush.verticalGradient(
                            if (isDark) {
                                listOf(Color(0xFF17203A), Color(0xFF0F2924))
                            } else {
                                listOf(Color(0xFFEEF2FF), Color(0xFFECFDF5))
                            }
                        )
                    )
                    .border(
                        width = 1.dp,
                        color = BrandIndigo.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(28.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    // Radial spotlight behind 3D character
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                (if (burstActive) BrandEmerald else BrandIndigo).copy(alpha = 0.28f),
                                Color.Transparent
                            ),
                            center = Offset(size.width / 2f, size.height / 2f),
                            radius = size.minDimension * 0.62f * glowPulse
                        ),
                        center = Offset(size.width / 2f, size.height / 2f),
                        radius = size.minDimension * 0.62f * glowPulse
                    )

                    // Floating sparkle/confetti dots
                    particles.forEach { p ->
                        val t = (particlePhase * p.speed + p.phase) % 1f
                        val y = size.height * (p.baseY - t * 0.88f)
                        val x = size.width * p.xFraction + sin(t * 2f * PI).toFloat() * 14f
                        val alpha = (sin(t * PI).toFloat()).coerceIn(0f, 1f) * if (burstActive) 0.95f else 0.58f
                        drawCircle(
                            color = p.color.copy(alpha = alpha),
                            radius = p.radiusDp.dp.toPx() * (if (burstActive) 1.3f else 1f),
                            center = Offset(x, y)
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(164.dp)
                        .graphicsLayer {
                            scaleX = mascotScale.value
                            scaleY = mascotScale.value
                            translationY = floatY.dp.toPx()
                            rotationZ = mascotTilt.value + gentleRotate
                            cameraDistance = 12f * density
                        }
                        .shadow(
                            elevation = 18.dp,
                            shape = RoundedCornerShape(30.dp),
                            ambientColor = BrandIndigo.copy(alpha = 0.35f),
                            spotColor = BrandEmerald.copy(alpha = 0.35f)
                        )
                        .clip(RoundedCornerShape(30.dp))
                        .border(
                            width = 2.5.dp,
                            brush = Brush.linearGradient(listOf(BrandIndigo, BrandEmerald)),
                            shape = RoundedCornerShape(30.dp)
                        )
                ) {
                    if (isPreview) {
                        Image(
                            painter = painterResource(R.drawable.img_3d_share_character),
                            contentDescription = "Dasmo SoundBox sharing mascot",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        AsyncImage(
                            model = R.drawable.img_3d_share_character,
                            contentDescription = "Dasmo SoundBox sharing mascot",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    }
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Share Dasmo SoundBox",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "Help fellow shopkeepers get instant UPI voice alerts. Send a download link or beam the full APK directly!",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    lineHeight = 19.sp
                )
            }

            // Primary Action: Share Link
            ThreeDActionButton(
                onClick = {
                    burstActive = true
                    onShareLogged(ShareMethod.LINK)
                    AppShareHelper.shareAppLink(context, effectiveUrl)
                    scope.launch {
                        delay(900)
                        burstActive = false
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("share_link_button"),
                height = 54.dp,
                containerColor = BrandIndigo,
                depthColor = Color(0xFF3730A3)
            ) {
                Icon(
                    imageVector = Icons.Default.Link,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Share Download Link",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }

            // Secondary Primary Action: Direct APK Sharing
            Button(
                onClick = {
                    if (isPreparingApk) return@Button
                    scope.launch {
                        isPreparingApk = true
                        burstActive = true
                        val result = AppShareHelper.prepareInstalledApkForShare(context)
                        isPreparingApk = false
                        result.onSuccess { apkFile ->
                            onShareLogged(ShareMethod.APK)
                            AppShareHelper.launchApkShareChooser(context, apkFile)
                        }.onFailure { err ->
                            Toast.makeText(
                                context,
                                err.message ?: "Could not prepare APK file.",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        delay(700)
                        burstActive = false
                    }
                },
                enabled = !isPreparingApk,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("share_direct_apk_button"),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = BrandEmerald,
                    contentColor = Color.White,
                    disabledContainerColor = BrandEmeraldDark.copy(alpha = 0.6f)
                )
            ) {
                AnimatedContent(
                    targetState = isPreparingApk,
                    transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.9f)) togetherWith fadeOut() },
                    label = "apkButtonState"
                ) { preparing ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        if (preparing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.2.dp,
                                color = Color.White
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "Preparing APK file…",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Android,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Send APK Directly",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                }
            }

            // Copy Link Row
            OutlinedButton(
                onClick = {
                    if (AppShareHelper.copyShareLink(context, effectiveUrl)) {
                        justCopied = true
                        onShareLogged(ShareMethod.COPY_LINK)
                        Toast.makeText(context, "Download link copied!", Toast.LENGTH_SHORT).show()
                        scope.launch {
                            delay(2200)
                            justCopied = false
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("copy_share_link_button"),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(
                    1.dp,
                    if (justCopied) BrandEmerald else MaterialTheme.colorScheme.outline
                )
            ) {
                Icon(
                    imageVector = if (justCopied) Icons.Default.Check else Icons.Default.ContentCopy,
                    contentDescription = null,
                    tint = if (justCopied) AppSemanticColors.emeraldText else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (justCopied) "Link Copied!" else effectiveUrl.removePrefix("https://"),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (justCopied) AppSemanticColors.emeraldText else MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
        }
    }
}
