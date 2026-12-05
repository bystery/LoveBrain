package com.lovebrain.app.ui.knowledge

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
import com.lovebrain.app.feature.knowledge.KnowledgeIntent
import com.lovebrain.app.feature.knowledge.KnowledgeScreenState
import com.lovebrain.app.viewmodel.KnowledgeViewModel

/** 知识库双视图（人物列表 / 人物详情 3 Tab）路由壳（Worker 任务 B 施工域） */
@Composable
fun KnowledgeRoute(viewModel: KnowledgeViewModel) {
    val state by viewModel.uiState.collectAsState()
    val palette = LoveBrainTheme.colors

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.paper)
            .padding(Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        when (val screen = state.screen) {
            KnowledgeScreenState.ListScreen -> {
                Text(
                    text = "知识库（共 ${state.snapshot.people.size} 位人物）",
                    style = LoveBrainText.Title,
                    color = palette.textPrimary
                )
                Button(
                    onClick = { viewModel.dispatch(KnowledgeIntent.EditPerson(null)) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("新建人物")
                }
            }
            is KnowledgeScreenState.Detail -> {
                Text(
                    text = state.activeDetail?.summary?.name ?: "人物详情",
                    style = LoveBrainText.Title,
                    color = palette.textPrimary
                )
                Text(
                    text = "当前 Tab：${screen.tab.name}",
                    style = LoveBrainText.Body,
                    color = palette.textSecondary
                )
                Button(
                    onClick = { viewModel.dispatch(KnowledgeIntent.GoList) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("返回人物列表")
                }
            }
        }
    }
}
