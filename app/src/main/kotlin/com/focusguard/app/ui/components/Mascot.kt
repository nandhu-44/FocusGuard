package com.focusguard.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import com.focusguard.app.R

enum class MascotPose(@get:DrawableRes @param:DrawableRes val drawable: Int) {
    SHIELD(R.drawable.mascot_shield),
    BLOCKED(R.drawable.mascot_blocked),
    EXAM(R.drawable.mascot_exam),
    SLEEPING(R.drawable.mascot_sleeping),
}

@Composable
fun Mascot(pose: MascotPose, size: Dp, modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(pose.drawable),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = modifier.size(size),
    )
}
