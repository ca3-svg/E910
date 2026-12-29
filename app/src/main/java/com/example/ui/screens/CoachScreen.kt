package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.MedicalInformation
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.CoachMessage
import com.example.data.HealthRecord
import com.example.data.MessageRole
import com.example.data.VisitPrep
import com.example.ui.CoachStreamingState
import com.example.ui.DataUiState
import com.example.ui.VisitPrepGenState
import com.example.ui.components.CautionBanner
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.SectionHeader

@Composable
fun CoachScreen(
    recordsState: DataUiState<List<HealthRecord>>,
    messagesState: DataUiState<List<CoachMessage>>,
    streamingState: CoachStreamingState,
    visitPrepsState: DataUiState<List<VisitPrep>>,
    prepGenState: VisitPrepGenState,
    onSendMessage: (String) -> Unit,
    onClearCoachError: () -> Unit,
    onGenerateVisitPrep: (focusNote: String, days: Int) -> Unit,
    onDeleteVisitPrep: (String) -> Unit,
    onClearPrepError: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val recordsCount = (recordsState as? DataUiState.Success)?.data?.size ?: 0

    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SectionHeader(
                title = "Personal Health Coach",
                subtitle = "$recordsCount stored record(s) available • E910 excluded"
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    modifier = Modifier.testTag("coach_tab_chat")
                ) {
                    Text("Coach Chat")
                }
                SegmentedButton(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                    modifier = Modifier.testTag("coach_tab_visit_prep")
                ) {
                    Text("Visit Prep")
                }
            }
        }

        if (selectedTab == 0) {
            CoachChatSection(
                messagesState = messagesState,
                streamingState = streamingState,
                onSendMessage = onSendMessage,
                onClearError = onClearCoachError,
                modifier = Modifier.weight(1f)
            )
        } else {
            VisitPrepSection(
                visitPrepsState = visitPrepsState,
                prepGenState = prepGenState,
                onGenerateVisitPrep = onGenerateVisitPrep,
                onDeleteVisitPrep = onDeleteVisitPrep,
                onClearError = onClearPrepError,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun CoachChatSection(
    messagesState: DataUiState<List<CoachMessage>>,
    streamingState: CoachStreamingState,
    onSendMessage: (String) -> Unit,
    onClearError: () -> Unit,
    modifier: Modifier = Modifier
) {
    var input by remember { mutableStateOf("") }
    val messages = (messagesState as? DataUiState.Success)?.data.orEmpty()
    val isBusy = streamingState is CoachStreamingState.Thinking || streamingState is CoachStreamingState.Streaming

    Column(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                CautionBanner(
                    title = "Not Medical Advice",
                    body = stringResource(R.string.not_medical_advice)
                )
            }

            if (messages.isEmpty() && streamingState is CoachStreamingState.Idle) {
                item {
                    EmptyStateCard(
                        icon = Icons.Outlined.Psychology,
                        title = "Start a thoughtful review",
                        body = "Ask about patterns across your logged entries, practical next steps, or questions to bring to your doctor. Responses stay grounded in your actual records and note uncertainty clearly.",
                        action = {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(
                                    "What should I track for 2 weeks before seeing my doctor about energy dips?",
                                    "How do I separate food reactions from sleep changes in my notes?",
                                    "Review my current entries and highlight any missing context."
                                ).forEach { starter ->
                                    TextButton(
                                        onClick = { onSendMessage(starter) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text("“$starter”", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    )
                }
            }

            items(messages, key = { it.id }) { msg ->
                ChatBubble(
                    isUser = msg.roleEnum == MessageRole.USER,
                    text = msg.text,
                    evidenceNote = msg.evidenceNote
                )
            }

            when (streamingState) {
                is CoachStreamingState.Thinking -> item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text("Reviewing your records and preparing a response…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                is CoachStreamingState.Streaming -> item {
                    ChatBubble(
                        isUser = false,
                        text = streamingState.partialText,
                        evidenceNote = "Streaming response…"
                    )
                }

                is CoachStreamingState.Error -> item {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = streamingState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onClearError) {
                                Text("Dismiss")
                            }
                        }
                    }
                }

                is CoachStreamingState.Idle -> Unit
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 2.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("Ask your health coach…") },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("coach_message_input"),
                    maxLines = 3,
                    enabled = !isBusy
                )
                Spacer(Modifier.width(6.dp))
                IconButton(
                    onClick = {
                        val toSend = input.trim()
                        if (toSend.isNotEmpty()) {
                            onSendMessage(toSend)
                            input = ""
                        }
                    },
                    enabled = !isBusy && input.isNotBlank(),
                    modifier = Modifier.testTag("coach_send_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Send message",
                        tint = if (!isBusy && input.isNotBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatBubble(
    isUser: Boolean,
    text: String,
    evidenceNote: String
) {
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Surface(
            color = if (isUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLowest,
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (isUser) 18.dp else 4.dp,
                bottomEnd = if (isUser) 4.dp else 18.dp
            ),
            modifier = Modifier.fillMaxWidth(0.92f)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                )
                if (evidenceNote.isNotBlank()) {
                    Text(
                        text = evidenceNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isUser) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.78f) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun VisitPrepSection(
    visitPrepsState: DataUiState<List<VisitPrep>>,
    prepGenState: VisitPrepGenState,
    onGenerateVisitPrep: (focusNote: String, days: Int) -> Unit,
    onDeleteVisitPrep: (String) -> Unit,
    onClearError: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focusNote by remember { mutableStateOf("") }
    var daysWindow by remember { mutableIntStateOf(30) }
    var pendingDeletePrepId by remember { mutableStateOf<String?>(null) }
    var wasGenerating by remember { mutableStateOf(false) }
    val preps = (visitPrepsState as? DataUiState.Success)?.data.orEmpty()
    val isGenerating = prepGenState is VisitPrepGenState.Generating

    LaunchedEffect(prepGenState) {
        if (wasGenerating && prepGenState is VisitPrepGenState.Idle) {
            focusNote = ""
        }
        wasGenerating = prepGenState is VisitPrepGenState.Generating
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Generate Clinician Visit Brief",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Creates a structured summary, data-gap limitations, and prioritized questions based strictly on your stored records.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(14, 30, 90).forEach { days ->
                            FilterChip(
                                selected = daysWindow == days,
                                onClick = { daysWindow = days },
                                label = { Text("${days}d") }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = focusNote,
                        onValueChange = { focusNote = it },
                        label = { Text("Appointment focus (optional)") },
                        placeholder = { Text("e.g., energy dips, inflammation, blood tests") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("visit_prep_focus_input"),
                        maxLines = 2
                    )
                    if (prepGenState is VisitPrepGenState.Error) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = MaterialTheme.shapes.small
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = prepGenState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = onClearError) { Text("OK") }
                            }
                        }
                    }
                    Button(
                        onClick = {
                            onGenerateVisitPrep(focusNote, daysWindow)
                        },
                        enabled = !isGenerating,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("generate_visit_prep_button"),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        if (isGenerating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Preparing brief…")
                        } else {
                            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Create Visit Prep Brief")
                        }
                    }
                }
            }
        }

        if (preps.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Outlined.MedicalInformation,
                    title = "No saved visit briefs yet",
                    body = "Generate a clinician summary above to keep talking points and questions synced for your next appointment."
                )
            }
        } else {
            items(preps, key = { it.id }) { prep ->
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(prep.title, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${prep.timeWindow} • ${prep.evidenceCount} record(s) cited",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { pendingDeletePrepId = prep.id }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete brief")
                            }
                        }
                        Text(prep.summary, style = MaterialTheme.typography.bodyMedium)
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Limitations: ${prep.limitations}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                        if (prep.questions.isNotEmpty()) {
                            Text(
                                "Questions to Ask Your Clinician",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            prep.questions.forEachIndexed { idx, q ->
                                Text(
                                    text = "${idx + 1}. $q",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }

    if (pendingDeletePrepId != null) {
        AlertDialog(
            onDismissRequest = { pendingDeletePrepId = null },
            title = { Text("Delete visit brief?") },
            text = { Text("This removes the saved clinician visit brief from your account.") },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeletePrepId?.let(onDeleteVisitPrep)
                        pendingDeletePrepId = null
                    }
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeletePrepId = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}
