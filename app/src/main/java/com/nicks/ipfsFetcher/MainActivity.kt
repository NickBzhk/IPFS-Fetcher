package com.nicks.ipfsFetcher

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nicks.ipfsFetcher.data.NabuRepository
import com.nicks.ipfsFetcher.ui.IpfsUiState
import com.nicks.ipfsFetcher.ui.IpfsViewModel
import com.nicks.ipfsFetcher.ui.theme.MyApplicationTheme

class MainActivity : ComponentActivity() {
    private val viewModel: IpfsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    IpfsScreen(
                        state = uiState,
                        onCidChange = viewModel::onCidChange,
                        onFetchClick = viewModel::fetchCurrentCid,
                        onPingClick = viewModel::refreshLatency,
                        modifier = Modifier.padding(innerPadding),
                    )
                }
            }
        }
    }
}

@Suppress("ktlint:standard:function-naming")
@Composable
private fun IpfsScreen(
    state: IpfsUiState,
    onCidChange: (String) -> Unit,
    onFetchClick: () -> Unit,
    onPingClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var isNodeInfoExpanded by remember { mutableStateOf(false) }

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Nabu IPFS Client",
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            text = "Нода: $REMOTE_NODE_MULTIADDR",
            style = MaterialTheme.typography.bodySmall,
        )
        Button(
            onClick = { isNodeInfoExpanded = !isNodeInfoExpanded },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (isNodeInfoExpanded) "Скрыть инфо о ноде" else "Показать инфо о ноде")
        }
        if (isNodeInfoExpanded) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Peer ID: $REMOTE_PEER_ID",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "DNS: $REMOTE_HOST",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "TCP port: $REMOTE_PORT",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "Multiaddr: $REMOTE_NODE_MULTIADDR",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        Text(
            text = "Latency: ${state.latencyText}",
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            text = state.statusMessage,
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.bodyMedium,
        )

        OutlinedTextField(
            value = state.cidInput,
            onValueChange = onCidChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("CID") },
            minLines = 2,
            keyboardOptions =
                KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                ),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = onPingClick,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Ping")
            }
        }

        Button(
            onClick = onFetchClick,
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.isLoading,
        ) {
            Text("Fetch CID")
        }

        if (state.isLoading) {
            CircularProgressIndicator()
        }

        Card(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp),
        ) {
            Text(
                text = state.resultText.ifBlank { "Результат появится здесь" },
                modifier = Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
