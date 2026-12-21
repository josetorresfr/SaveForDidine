package com.savefordidine.app

import android.graphics.ImageDecoder
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Trials A and B: the sign-in state, then what was kept and how long it took. The real screens come in lot 4. */
class MainActivity : ComponentActivity() {
    private val account by viewModels<AccountViewModel>()

    override fun onStart() {
        super.onStart()
        account.refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val storage = (application as App).storage
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    val saved by remember { storage.items.all() }.collectAsState(null)
                    Column(Modifier.safeDrawingPadding().padding(horizontal = 16.dp), Arrangement.spacedBy(16.dp)) {
                        AccountPanel(account) // above the list, so it never scrolls out of view
                        if (saved?.isEmpty() == true) Text(stringResource(R.string.empty))
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            items(saved.orEmpty(), key = { it.id }) { ItemRow(it, storage.imageFile(it)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ItemRow(item: Item, file: File) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (item.imageType != null) Thumbnail(file)
        Column {
            Text(item.url ?: stringResource(R.string.image), maxLines = 2)
            item.note?.let { Text(it, maxLines = 2, style = MaterialTheme.typography.bodySmall) }
            item.savedInMs?.let {
                Text(stringResource(R.string.saved_in, it), style = MaterialTheme.typography.bodySmall)
            }
            item.closedInMs?.let {
                Text(stringResource(R.string.closed_in, it), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun Thumbnail(file: File) {
    val bitmap by produceState<ImageBitmap?>(null, file) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                    decoder.setTargetSampleSize(maxOf(1, minOf(info.size.width, info.size.height) / 200))
                }.asImageBitmap()
            }.getOrNull()
        }
    }
    bitmap?.let { Image(it, null, Modifier.size(72.dp)) }
}
