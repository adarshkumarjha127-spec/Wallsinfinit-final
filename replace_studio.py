import re

file_path = "app/src/main/java/com/example/DashboardComponents.kt"

with open(file_path, "r", encoding="utf-8") as f:
    content = f.read()

# Locate the Zone 2 start marker
zone2_marker = "// ==========================================\n// ZONE 2 — CREATE (CUSTOMIZE MOTION & EFFECTS)\n// =========================================="

# Locate the Zone 3 start marker
zone3_marker = "// ==========================================\n// ZONE 3 — EXPERIENCE (AUTOMATION & HEALTH)\n// =========================================="

start_idx = content.find(zone2_marker)
end_idx = content.find(zone3_marker)

if start_idx == -1:
    print("Error: Zone 2 marker not found!")
    exit(1)

if end_idx == -1:
    print("Error: Zone 3 marker not found!")
    exit(1)

new_zone2_content = """// ==========================================
// ZONE 2 — CREATE (CUSTOMIZE MOTION & EFFECTS)
// ==========================================

enum class StudioSheetState {
    COLLAPSED, EXPANDED
}

@Composable
fun StudioIntensityGauge(
    value: Float, // 0.5f to 2.0f
    label: String,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(80.dp)
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    val delta = (dragAmount.x - dragAmount.y) / 250f
                    val newValue = (value + delta).coerceIn(0.5f, 2.0f)
                    onValueChange(newValue)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeWidth = 4.dp.toPx()
            val sizePx = size.width
            val radius = (sizePx - strokeWidth) / 2f
            
            drawArc(
                color = Color.White.copy(alpha = 0.1f),
                startAngle = 135f,
                sweepAngle = 270f,
                useCenter = false,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
            
            val sweepAngle = ((value - 0.5f) / 1.5f) * 270f
            drawArc(
                color = Color.White,
                startAngle = 135f,
                sweepAngle = sweepAngle,
                useCenter = false,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
        }
        
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = label,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = f"{int((value - 0.5) / 1.5 * 100)}%",
                color = Color.White.copy(alpha = 0.5f),
                fontSize = 9.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
fun CreateTabContent(
    activeWallpaper: Wallpaper?,
    settings: AppSettings?,
    animStyles: List<Pair<String, String>>,
    viewModel: WallpaperViewModel
) {
    val context = LocalContext.current
    var isSheetVisible by remember { mutableStateOf(true) }
    var sheetState by remember { mutableStateOf(StudioSheetState.COLLAPSED) }
    
    val sheetHeightFraction = if (sheetState == StudioSheetState.EXPANDED) 0.72f else 0.46f
    
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0F0F11))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = 80.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp)
            ) {
                Text(
                    text = "Walls Infinit",
                    fontWeight = FontWeight.Medium,
                    fontSize = 18.sp,
                    color = Color.White.copy(alpha = 0.5f),
                    letterSpacing = (-0.5).sp
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Studio",
                    fontWeight = FontWeight.Bold,
                    fontSize = 32.sp,
                    color = Color.White
                )
            }
            
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 24.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(32.dp))
                    .border(
                        width = 1.dp,
                        color = Color.White.copy(alpha = 0.08f),
                        shape = RoundedCornerShape(32.dp)
                    )
                    .clickable {
                        isSheetVisible = !isSheetVisible
                    }
                    .testTag("wallpaper_preview_card")
            ) {
                if (activeWallpaper != null) {
                    InteractiveWallpaperPreview(
                        wallpaper = activeWallpaper,
                        settings = settings
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color(0xFF2E1065), Color(0xFF0F172A))
                                )
                            )
                    )
                }
                
                if (!isSheetVisible || sheetState == StudioSheetState.COLLAPSED) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f))
                                )
                            )
                    )
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = if (isSheetVisible) 220.dp else 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = activeWallpaper?.title ?: "Cosmic Flow",
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = activeWallpaper?.title ?: "Cosmic Flow",
                            color = Color.White.copy(alpha = 0.6f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Normal
                        )
                    }
                }
            }
        }
        
        AnimatedVisibility(
            visible = isSheetVisible,
            enter = androidx.compose.animation.slideInVertically(
                initialOffsetY = { it }
            ) + fadeIn(),
            exit = androidx.compose.animation.slideOutVertically(
                targetOffsetY = { it }
            ) + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            BoxWithConstraints {
                val maxHeight = maxHeight
                val sheetHeight = maxHeight * sheetHeightFraction
                
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(sheetHeight)
                        .clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color(0xFF161618).copy(alpha = 0.95f),
                                    Color(0xFF0C0C0E).copy(alpha = 0.98f)
                                )
                            )
                        )
                        .border(
                            width = 1.dp,
                            color = Color.White.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
                        )
                        .padding(horizontal = 24.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 36.dp, height = 4.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.25f))
                                    .clickable {
                                        sheetState = if (sheetState == StudioSheetState.COLLAPSED) {
                                            StudioSheetState.EXPANDED
                                        } else {
                                            StudioSheetState.COLLAPSED
                                        }
                                    }
                            )
                        }
                        
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        ) {
                            Text(
                                text = "Motion Style",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(bottom = 12.dp)
                            )
                            
                            val motionStyles = listOf("Kinetic", "Ethereal", "Pulse", "Fluid")
                            val activeStyleLabel = when (settings?.animationType) {
                                "parallax" -> "Kinetic"
                                "drift" -> "Ethereal"
                                "pulse" -> "Pulse"
                                "aura" -> "Fluid"
                                else -> "Kinetic"
                            }
                            
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                motionStyles.forEach { style ->
                                    val isStyleSelected = activeStyleLabel == style
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(if (isStyleSelected) Color.White else Color.White.copy(alpha = 0.05f))
                                            .border(
                                                width = 1.dp,
                                                color = if (isStyleSelected) Color.Transparent else Color.White.copy(alpha = 0.1f),
                                                shape = RoundedCornerShape(50)
                                            )
                                            .clickable {
                                                val typeKey = when (style) {
                                                    "Kinetic" -> "parallax"
                                                    "Ethereal" -> "drift"
                                                    "Pulse" -> "pulse"
                                                    "Fluid" -> "aura"
                                                    else -> "parallax"
                                                }
                                                viewModel.updateAnimationType(typeKey)
                                            }
                                            .padding(horizontal = 18.dp, vertical = 8.dp)
                                    ) {
                                        Text(
                                            text = style,
                                            color = if (isStyleSelected) Color.Black else Color(0xFFE4E4E7),
                                            fontSize = 13.sp,
                                            fontWeight = if (isStyleSelected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                }
                            }
                            
                            Spacer(modifier = Modifier.height(18.dp))
                            
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Smoothness",
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Cloud,
                                        contentDescription = "Calm Icon",
                                        tint = Color.White.copy(alpha = 0.5f),
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "Calm",
                                        color = Color.White.copy(alpha = 0.5f),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                            
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = "Tuning",
                                    tint = Color.White.copy(alpha = 0.4f),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Slider(
                                    value = settings?.animationSpeed ?: 1.0f,
                                    onValueChange = { viewModel.updateAnimationSpeed(it) },
                                    valueRange = 0.2f..3.0f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = Color.White,
                                        activeTrackColor = Color.White,
                                        inactiveTrackColor = Color.White.copy(alpha = 0.15f)
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            
                            Spacer(modifier = Modifier.height(14.dp))
                            
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(Color.White)
                                        .padding(horizontal = 18.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = "Home Screen",
                                        color = Color.Black,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "Lock Screen",
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    
                                    val isLockActive = settings?.lockAnimationType != "none"
                                    Switch(
                                        checked = isLockActive,
                                        onCheckedChange = { checked ->
                                            viewModel.updateLockAnimationType(if (checked) "drift" else "none")
                                        },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = Color.White,
                                            checkedTrackColor = Color.White.copy(alpha = 0.4f),
                                            uncheckedThumbColor = Color.Gray,
                                            uncheckedTrackColor = Color.White.copy(alpha = 0.05f)
                                        )
                                    )
                                }
                            }
                            
                            Spacer(modifier = Modifier.height(20.dp))
                            
                            Text(
                                text = "Effect Intensity",
                                color = Color.White.copy(alpha = 0.5f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.sp,
                                modifier = Modifier.padding(bottom = 10.dp)
                            )
                            
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                StudioIntensityGauge(
                                    value = settings?.motionIntensity ?: 1.0f,
                                    label = activeStyleLabel,
                                    onValueChange = { viewModel.updateMotionIntensity(it) }
                                )
                                
                                if (sheetState == StudioSheetState.EXPANDED) {
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(Color.White.copy(alpha = 0.05f))
                                            .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(50))
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        IconButton(
                                            onClick = {
                                                val currentIndex = motionStyles.indexOf(activeStyleLabel)
                                                val prevIndex = if (currentIndex <= 0) motionStyles.size - 1 else currentIndex - 1
                                                val prevStyle = motionStyles[prevIndex]
                                                val typeKey = when (prevStyle) {
                                                    "Kinetic" -> "parallax"
                                                    "Ethereal" -> "drift"
                                                    "Pulse" -> "pulse"
                                                    "Fluid" -> "aura"
                                                    else -> "parallax"
                                                }
                                                viewModel.updateAnimationType(typeKey)
                                            },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.ChevronLeft,
                                                contentDescription = "Previous",
                                                tint = Color.White,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                        
                                        Text(
                                            text = activeStyleLabel,
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        
                                        IconButton(
                                            onClick = {
                                                val currentIndex = motionStyles.indexOf(activeStyleLabel)
                                                val nextIndex = (currentIndex + 1) % motionStyles.size
                                                val nextStyle = motionStyles[nextIndex]
                                                val typeKey = when (nextStyle) {
                                                    "Kinetic" -> "parallax"
                                                    "Ethereal" -> "drift"
                                                    "Pulse" -> "pulse"
                                                    "Fluid" -> "aura"
                                                    else -> "parallax"
                                                }
                                                viewModel.updateAnimationType(typeKey)
                                            },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.ChevronRight,
                                                contentDescription = "Next",
                                                tint = Color.White,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                } else {
                                    Button(
                                        onClick = {
                                            Toast.makeText(context, f"Applying Wallpaper: {activeWallpaper?.title or 'Cosmic Flow'}", Toast.LENGTH_SHORT).show()
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color.White),
                                        shape = RoundedCornerShape(50),
                                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp)
                                    ) {
                                        Text("Apply Wallpaper", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                        
                        if (sheetState == StudioSheetState.EXPANDED) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        Toast.makeText(context, "Applying Wallpaper...", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier.weight(1f),
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                    shape = RoundedCornerShape(50),
                                    contentPadding = PaddingValues(vertical = 12.dp)
                                ) {
                                    Text("Apply Wallpaper", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                }
                                
                                Button(
                                    onClick = {
                                        val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
                                            putExtra(
                                                WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                                                ComponentName(context, MotionWallpaperService::class.java)
                                            )
                                        }
                                        try {
                                            context.startActivity(intent)
                                        } catch (e: Exception) {
                                            try {
                                                val chooserIntent = Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)
                                                context.startActivity(chooserIntent)
                                            } catch (e2: Exception) {
                                                Toast.makeText(context, "Live preview opened", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color.White),
                                    shape = RoundedCornerShape(50),
                                    contentPadding = PaddingValues(vertical = 12.dp)
                                ) {
                                    Text("Live Preview", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}


"""

# Replace content
modified_content = content[:start_idx] + new_zone2_content + content[end_idx:]

with open(file_path, "w", encoding="utf-8") as f:
    f.write(modified_content)

print("Replacement successful!")
