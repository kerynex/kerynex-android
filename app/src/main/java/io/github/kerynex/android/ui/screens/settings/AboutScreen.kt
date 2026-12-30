package io.github.kerynex.android.ui.screens.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.kerynex.android.BuildConfig
import io.github.kerynex.android.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit) {
    var notices by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val navigateUp: () -> Unit = {
        when {
            selected != null -> selected = null
            notices -> notices = false
            else -> onBack()
        }
    }
    BackHandler(enabled = notices, onBack = navigateUp)
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(selected ?: stringResource(if (notices) R.string.about_notices else R.string.about_title),
                        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                },
                navigationIcon = {
                    IconButton(onClick = navigateUp) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                }
            )
        }
    ) { padding ->
        if (notices) {
            NoticeBrowser(selected, Modifier.padding(padding)) { selected = it }
            return@Scaffold
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(48.dp))

            Icon(
                painter = painterResource(R.drawable.ic_kerynex_logo),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(80.dp)
            )

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = stringResource(R.string.about_version, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            TextButton(onClick = { notices = true }) {
                Text(stringResource(R.string.about_notices))
            }

            Spacer(modifier = Modifier.height(24.dp))

            io.github.kerynex.android.ui.ServiceNotice()
            Text(
                text = stringResource(R.string.about_copyright),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun NoticeBrowser(selected: String?, modifier: Modifier, onSelect: (String) -> Unit) {
    val assets = LocalContext.current.assets
    val listState = rememberLazyListState()
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(query) { listState.scrollToItem(0) }
    val index by produceState<Map<String, List<String>>?>(null, assets) {
        value = withContext(Dispatchers.IO) {
            assets.open("third-party/index.tsv").bufferedReader().useLines { lines ->
                lines.groupBy({ it.substringBefore('\t') }, { it.substringAfter('\t') })
            }
        }
    }
    val entries = index
    when {
        entries == null -> Box(modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        selected == null -> Column(modifier) {
            val matches = remember(entries, query) {
                entries.keys.filter { it.contains(query.trim(), ignoreCase = true) }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                label = { Text(stringResource(R.string.notice_search)) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            )
            if (matches.isEmpty()) {
                Text(stringResource(R.string.notice_empty), Modifier.padding(16.dp))
            } else {
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState) {
                    items(matches, key = { it }) { name ->
                        ListItem(
                            headlineContent = { Text(name) },
                            modifier = Modifier.clickable { onSelect(name) }
                        )
                    }
                }
            }
        }
        else -> {
            // A library can have different notices in multiple runtime dependencies.
            val parts by produceState<List<List<String>>?>(null, selected, entries) {
                value = withContext(Dispatchers.IO) {
                    entries.getValue(selected).map { hash ->
                        assets.open("third-party/$hash.txt").bufferedReader().useLines { lines ->
                            lines.chunked(24).map { it.joinToString("\n") }.toList()
                        }
                    }
                }
            }
            val documents = parts
            if (documents == null) {
                Box(modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            } else {
                LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
                    documents.forEachIndexed { i, chunks ->
                        if (i > 0) item { HorizontalDivider(Modifier.padding(vertical = 16.dp)) }
                        items(chunks) { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        }
    }
}
