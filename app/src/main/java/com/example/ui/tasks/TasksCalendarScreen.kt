package com.example.ui.tasks

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.NoteType
import com.example.data.local.PriorityLevel
import com.example.data.local.ReminderEntity
import com.example.data.local.RepeatType
import com.example.data.repository.NotesRepository
import com.example.domain.reminders.ReminderScheduler
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TasksCalendarScreen(
    notesRepository: NotesRepository,
    onOpenNote: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val allTasks by notesRepository.observeAllChecklistItems().collectAsStateWithLifecycle(initialValue = emptyList())
    val allReminders by notesRepository.observeAllReminders().collectAsStateWithLifecycle(initialValue = emptyList())
    val activeNotes by notesRepository.observeActiveNotes().collectAsStateWithLifecycle(initialValue = emptyList())
    val notesById = remember(activeNotes) { activeNotes.associateBy { it.id } }

    var showCompleted by remember { mutableStateOf(false) }
    var viewMode by remember { mutableStateOf("TASKS") } // TASKS, REMINDERS, CALENDAR
    var showNewReminderDialog by remember { mutableStateOf(false) }
    var showNewTaskDialog by remember { mutableStateOf(false) }

    val notifPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) {
            scope.launch { snackbarHostState.showSnackbar("Notification permission denied; reminders saved locally only.") }
        }
    }

    val filteredTasks = remember(allTasks, showCompleted) {
        allTasks.filter { it.isChecked == showCompleted }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Tasks, Reminders & Calendar") },
                actions = {
                    IconButton(onClick = { showNewTaskDialog = true }, modifier = Modifier.testTag("tasks_add_task")) {
                        Icon(Icons.Default.AddTask, contentDescription = "New Task")
                    }
                    IconButton(onClick = { showNewReminderDialog = true }, modifier = Modifier.testTag("tasks_add_reminder")) {
                        Icon(Icons.Default.AlarmAdd, contentDescription = "New Reminder")
                    }
                }
            )
        }
    ) { innerPadding ->
        BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            val isTablet = maxWidth >= 600.dp
            val gridColumns = if (isTablet) GridCells.Adaptive(minSize = 300.dp) else GridCells.Fixed(1)
            val contentPad = if (isTablet) 20.dp else 16.dp

            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = contentPad, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(selected = viewMode == "TASKS", onClick = { viewMode = "TASKS" }, label = { Text("Tasks (${allTasks.count { !it.isChecked }})") }, modifier = Modifier.heightIn(min = 48.dp))
                    FilterChip(selected = viewMode == "REMINDERS", onClick = { viewMode = "REMINDERS" }, label = { Text("Reminders (${allReminders.count { !it.isCompleted }})") }, modifier = Modifier.heightIn(min = 48.dp))
                    FilterChip(selected = viewMode == "CALENDAR", onClick = { viewMode = "CALENDAR" }, label = { Text("Calendar") }, modifier = Modifier.heightIn(min = 48.dp))
                }

                when (viewMode) {
                    "TASKS" -> {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = contentPad),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(selected = !showCompleted, onClick = { showCompleted = false }, label = { Text("Pending") }, modifier = Modifier.heightIn(min = 48.dp))
                            FilterChip(selected = showCompleted, onClick = { showCompleted = true }, label = { Text("Completed") }, modifier = Modifier.heightIn(min = 48.dp))
                        }
                        LazyVerticalGrid(
                            columns = gridColumns,
                            contentPadding = PaddingValues(contentPad),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            if (filteredTasks.isEmpty()) {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    Text(if (showCompleted) "No completed tasks yet." else "All tasks complete!", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            } else {
                                items(filteredTasks, key = { it.id }) { item ->
                                    val noteTitle = notesById[item.noteId]?.let { if (it.isLocked) "Locked Note" else it.title } ?: "Note"
                                    Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Checkbox(
                                                checked = item.isChecked,
                                                onCheckedChange = { scope.launch { notesRepository.toggleChecklistItem(item) } }
                                            )
                                            Column(modifier = Modifier.weight(1f).clickable { onOpenNote(item.noteId) }) {
                                                Text(
                                                    item.text,
                                                    textDecoration = if (item.isChecked) TextDecoration.LineThrough else TextDecoration.None,
                                                    fontWeight = FontWeight.Medium
                                                )
                                                Text("${item.priority} • $noteTitle", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            IconButton(onClick = { scope.launch { notesRepository.deleteChecklistItem(item) } }) {
                                                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Task")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    "REMINDERS" -> {
                        LazyVerticalGrid(
                            columns = gridColumns,
                            contentPadding = PaddingValues(contentPad),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            if (allReminders.isEmpty()) {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    Text("No reminders scheduled yet. Tap the Alarm+ button above.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            } else {
                                items(allReminders, key = { it.id }) { rem ->
                                    val timeStr = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(rem.triggerAtMillis))
                                    Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                                        ListItem(
                                            headlineContent = {
                                                Text(
                                                    rem.title,
                                                    textDecoration = if (rem.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            },
                                            supportingContent = { Text("$timeStr • ${rem.repeatType} • ${rem.priority}") },
                                            leadingContent = {
                                                Checkbox(
                                                    checked = rem.isCompleted,
                                                    onCheckedChange = { done ->
                                                        scope.launch {
                                                            notesRepository.saveReminder(rem.copy(isCompleted = done))
                                                            if (done) ReminderScheduler.cancelReminder(context, rem.id)
                                                        }
                                                    }
                                                )
                                            },
                                            trailingContent = {
                                                IconButton(onClick = {
                                                    scope.launch {
                                                        ReminderScheduler.cancelReminder(context, rem.id)
                                                        notesRepository.deleteReminder(rem.id)
                                                    }
                                                }) {
                                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Reminder")
                                                }
                                            },
                                            modifier = Modifier.clickable { onOpenNote(rem.noteId) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    "CALENDAR" -> {
                        val cal = remember { Calendar.getInstance() }
                        var selectedDayOfMonth by remember { mutableIntStateOf(cal.get(Calendar.DAY_OF_MONTH)) }
                        val maxDays = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                        val monthTitle = SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(cal.time)

                        val reminderDays = remember(allReminders) {
                            allReminders.map { r ->
                                Calendar.getInstance().apply { timeInMillis = r.triggerAtMillis }.get(Calendar.DAY_OF_MONTH)
                            }.toSet()
                        }
                        val selectedDayReminders = remember(allReminders, selectedDayOfMonth) {
                            allReminders.filter { r ->
                                Calendar.getInstance().apply { timeInMillis = r.triggerAtMillis }.get(Calendar.DAY_OF_MONTH) == selectedDayOfMonth
                            }
                        }
                        val weeks = remember(maxDays) { (1..maxDays).chunked(7) }

                        if (isTablet) {
                            Row(
                                modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(20.dp)
                            ) {
                                Column(modifier = Modifier.weight(1.15f).fillMaxHeight()) {
                                    Text(monthTitle, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 12.dp))
                                    weeks.forEach { week ->
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            week.forEach { day ->
                                                val isSel = day == selectedDayOfMonth
                                                val hasEvent = day in reminderDays
                                                Column(
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.Center,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .heightIn(min = 56.dp)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f))
                                                        .clickable { selectedDayOfMonth = day }
                                                        .padding(vertical = 8.dp)
                                                ) {
                                                    Text(
                                                        "$day",
                                                        style = MaterialTheme.typography.titleSmall,
                                                        color = if (isSel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
                                                    )
                                                    if (hasEvent) {
                                                        Spacer(Modifier.height(3.dp))
                                                        Box(
                                                            modifier = Modifier
                                                                .size(6.dp)
                                                                .clip(CircleShape)
                                                                .background(if (isSel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.secondary)
                                                        )
                                                    }
                                                }
                                            }
                                            repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
                                        }
                                        Spacer(Modifier.height(6.dp))
                                    }
                                }

                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.weight(0.85f).fillMaxHeight()
                                ) {
                                    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                                        Text("Items on Day $selectedDayOfMonth", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        Spacer(Modifier.height(10.dp))
                                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            if (selectedDayReminders.isEmpty()) {
                                                item { Text("No reminders on this day.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                            } else {
                                                items(selectedDayReminders, key = { it.id }) { rem ->
                                                    Card(modifier = Modifier.fillMaxWidth().clickable { onOpenNote(rem.noteId) }) {
                                                        ListItem(
                                                            headlineContent = { Text(rem.title, fontWeight = FontWeight.SemiBold) },
                                                            supportingContent = { Text("${SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(rem.triggerAtMillis))} • ${rem.repeatType}") }
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                                Text(monthTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 8.dp))
                                weeks.forEach { week ->
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        week.forEach { day ->
                                            val isSel = day == selectedDayOfMonth
                                            val hasEvent = day in reminderDays
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                                                    .clickable { selectedDayOfMonth = day }
                                                    .padding(vertical = 6.dp)
                                            ) {
                                                Text(
                                                    "$day",
                                                    color = if (isSel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal
                                                )
                                                if (hasEvent) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(6.dp)
                                                            .clip(CircleShape)
                                                            .background(if (isSel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.secondary)
                                                    )
                                                }
                                            }
                                        }
                                        repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                    Spacer(Modifier.height(4.dp))
                                }

                                Spacer(Modifier.height(10.dp))
                                Text("Items on Day $selectedDayOfMonth", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                                    if (selectedDayReminders.isEmpty()) {
                                        item { Text("No reminders on this day.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                    } else {
                                        items(selectedDayReminders, key = { it.id }) { rem ->
                                            Card(modifier = Modifier.fillMaxWidth().clickable { onOpenNote(rem.noteId) }) {
                                                ListItem(
                                                    headlineContent = { Text(rem.title) },
                                                    supportingContent = { Text("${SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(rem.triggerAtMillis))} • ${rem.repeatType}") }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewTaskDialog) {
        var taskText by remember { mutableStateOf("") }
        var prio by remember { mutableStateOf(PriorityLevel.MEDIUM) }
        AlertDialog(
            onDismissRequest = { showNewTaskDialog = false },
            title = { Text("Create Standalone Task") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = taskText, onValueChange = { taskText = it }, label = { Text("Task description") })
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PriorityLevel.entries.forEach { p ->
                            FilterChip(selected = prio == p, onClick = { prio = p }, label = { Text(p.labelEn) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (taskText.isNotBlank()) {
                        scope.launch {
                            val note = notesRepository.createNote(title = "Task List", noteType = NoteType.CHECKLIST)
                            notesRepository.addChecklistItem(note.id, taskText, prio)
                        }
                    }
                    showNewTaskDialog = false
                }) { Text("Add Task") }
            },
            dismissButton = { TextButton(onClick = { showNewTaskDialog = false }) { Text("Cancel") } }
        )
    }

    if (showNewReminderDialog) {
        var title by remember { mutableStateOf("") }
        var delayMinsStr by remember { mutableStateOf("15") }
        var repeat by remember { mutableStateOf(RepeatType.ONE_TIME) }
        var prio by remember { mutableStateOf(PriorityLevel.HIGH) }
        AlertDialog(
            onDismissRequest = { showNewReminderDialog = false },
            title = { Text("Schedule Reminder") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Reminder Title") })
                    OutlinedTextField(value = delayMinsStr, onValueChange = { delayMinsStr = it }, label = { Text("Minutes from now") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PriorityLevel.entries.forEach { p ->
                            FilterChip(selected = prio == p, onClick = { prio = p }, label = { Text(p.labelEn) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(RepeatType.ONE_TIME, RepeatType.DAILY, RepeatType.WEEKLY, RepeatType.MONTHLY).forEach { r ->
                            FilterChip(selected = repeat == r, onClick = { repeat = r }, label = { Text(r.labelEn) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    ) {
                        notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    val mins = delayMinsStr.toLongOrNull()?.coerceAtLeast(1L) ?: 15L
                    scope.launch {
                        val targetNote = activeNotes.firstOrNull { !it.isLocked }
                            ?: notesRepository.createNote(title = title.ifBlank { "Reminder Note" })
                        val rem = ReminderEntity(
                            noteId = targetNote.id,
                            title = title.ifBlank { "ALINE Reminder" },
                            triggerAtMillis = System.currentTimeMillis() + mins * 60_000L,
                            repeatType = repeat.name,
                            priority = prio.name
                        )
                        notesRepository.saveReminder(rem)
                        ReminderScheduler.scheduleReminder(context, rem)
                        snackbarHostState.showSnackbar("Reminder scheduled in $mins min.")
                    }
                    showNewReminderDialog = false
                }) { Text("Set Alarm") }
            },
            dismissButton = { TextButton(onClick = { showNewReminderDialog = false }) { Text("Cancel") } }
        )
    }
}
