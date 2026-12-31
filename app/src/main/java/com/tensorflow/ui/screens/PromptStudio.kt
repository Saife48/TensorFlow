package com.tensorflow.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tensorflow.MainViewModel
import com.tensorflow.engine.PromptStore

@Composable
fun PromptStudio(vm: MainViewModel, showInfo: Boolean, recents: List<String>) {
    val s = vm.state

    // Local undo/redo stacks for prompt editing; rapid typing coalesces into one step.
    var undoStack by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var redoStack by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var lastSnapshot by remember { mutableStateOf(s.prompt to s.negative) }
    var lastEditMs by remember { mutableLongStateOf(0L) }

    fun commit(prompt: String, negative: String) {
        if (prompt != lastSnapshot.first || negative != lastSnapshot.second) {
            val now = System.currentTimeMillis()
            val coalesce = lastEditMs > 0L && now - lastEditMs < 800L && undoStack.isNotEmpty()
            if (!coalesce) undoStack = (undoStack + lastSnapshot).takeLast(30)
            redoStack = emptyList()
            lastSnapshot = prompt to negative
            lastEditMs = now
        }
    }

    fun undo() {
        val prev = undoStack.lastOrNull() ?: return
        undoStack = undoStack.dropLast(1)
        redoStack = (redoStack + (s.prompt to s.negative)).takeLast(30)
        lastSnapshot = prev
        vm.update { it.copy(prompt = prev.first, negative = prev.second) }
    }

    fun redo() {
        val next = redoStack.lastOrNull() ?: return
        redoStack = redoStack.dropLast(1)
        undoStack = (undoStack + (s.prompt to s.negative)).takeLast(30)
        lastSnapshot = next
        vm.update { it.copy(prompt = next.first, negative = next.second) }
    }

    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { undo() }, enabled = undoStack.isNotEmpty()) { Text("Undo") }
            OutlinedButton(onClick = { redo() }, enabled = redoStack.isNotEmpty()) { Text("Redo") }
            TextButton(onClick = {
                vm.update { it.copy(prompt = "", negative = "") }
                commit("", "")
            }) { Text("Clear") }
        }
        OutlinedTextField(
            value = s.prompt,
            onValueChange = { v ->
                vm.update { it.copy(prompt = v) }
                commit(v, s.negative)
            },
            label = { Text("Prompt") },
            minLines = 3,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = s.negative,
            onValueChange = { v ->
                vm.update { it.copy(negative = v) }
                commit(s.prompt, v)
            },
            label = { Text("Negative prompt") },
            minLines = 2,
            modifier = Modifier.fillMaxWidth()
        )
        if (showInfo) {
            Text(
                "Describe your scene in the prompt; list unwanted traits in the negative prompt. " +
                    "Prompts are processed on-device only.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(6.dp))
        Text("Templates", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            PromptStore.BUILTIN_TEMPLATES.forEach { t ->
                FilterChip(
                    selected = false,
                    onClick = {
                        vm.update { it.copy(prompt = t.prompt, negative = t.negative) }
                        commit(t.prompt, t.negative)
                    },
                    label = { Text(t.name) }
                )
            }
        }
        if (recents.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text("Recent prompts", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                recents.take(12).forEach { p ->
                    FilterChip(
                        selected = false,
                        onClick = {
                            vm.update { it.copy(prompt = p) }
                            commit(p, s.negative)
                        },
                        label = { Text(p.take(34), maxLines = 1) }
                    )
                }
            }
        }
    }
}
