package com.lovebrain.app.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.lovebrain.app.core.designsystem.LoveBrainText
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.profile.ProfileIntent
import com.lovebrain.app.viewmodel.ProfileViewModel

/** 「我的」页面路由壳（Worker 任务 C 施工域） */
@Composable
fun ProfileRoute(viewModel: ProfileViewModel) {
    val state by viewModel.uiState.collectAsState()
    val palette = LoveBrainTheme.colors

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.paper)
            .padding(Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        Text(
            text = state.profile.name.ifBlank { "我的资料" },
            style = LoveBrainText.Title,
            color = palette.textPrimary
        )
        Text(
            text = state.profile.intro.ifBlank { "补充你的资料后，回复与分享建议会更贴近你的风格。" },
            style = LoveBrainText.Body,
            color = palette.textSecondary
        )
        Button(
            onClick = { viewModel.dispatch(ProfileIntent.OpenBaseEditor) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("编辑资料")
        }
    }
}
