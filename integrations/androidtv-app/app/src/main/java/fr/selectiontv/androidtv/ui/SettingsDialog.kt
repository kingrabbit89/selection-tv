package fr.selectiontv.androidtv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.selectiontv.androidtv.data.JellyfinClient
import fr.selectiontv.androidtv.model.JellyfinConfig
import fr.selectiontv.androidtv.model.QuickConnectSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsOverlay(
    currentConfig: JellyfinConfig,
    indexedCount: Int,
    jellyfinClient: JellyfinClient,
    onConnected: (JellyfinConfig) -> Unit,
    onDisconnect: () -> Unit,
    onResync: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val firstFocus = remember { FocusRequester() }
    var serverUrl by remember { mutableStateOf(currentConfig.serverUrl.ifBlank { "http://192.168.1.10:8096" }) }
    var username by remember { mutableStateOf(currentConfig.username) }
    var password by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf("") }
    var isError by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var quickConnect by remember { mutableStateOf<QuickConnectSession?>(null) }

    LaunchedEffect(Unit) {
        runCatching { firstFocus.requestFocus() }
    }

    // Automatic Quick Connect polling while code is displayed
    LaunchedEffect(quickConnect) {
        val qc = quickConnect ?: return@LaunchedEffect
        for (attempt in 0 until 90) {
            delay(2000)
            val result = runCatching { jellyfinClient.pollQuickConnect(serverUrl, qc.secret) }.getOrNull()
            if (result != null) {
                quickConnect = null
                statusMessage = "Connecté en tant que ${result.username}"
                isError = false
                onConnected(result)
                return@LaunchedEffect
            }
        }
        quickConnect = null
        statusMessage = "Code expiré. Relancez la connexion rapide."
        isError = true
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = CinemaColors.Ivory,
        unfocusedTextColor = CinemaColors.InkSoft,
        focusedBorderColor = CinemaColors.Gold,
        unfocusedBorderColor = CinemaColors.Line,
        focusedLabelColor = CinemaColors.Gold,
        unfocusedLabelColor = CinemaColors.Muted,
        cursorColor = CinemaColors.Gold,
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xE806080C)),
        contentAlignment = Alignment.Center,
    ) {
        val shape = RoundedCornerShape(12.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth(0.76f)
                .clip(shape)
                .background(Color(0xF612161F))
                .border(1.dp, Color(0x33F6F1E7), shape)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "CONNEXION JELLYFIN",
                color = CinemaColors.Gold,
                fontSize = 11.sp,
                fontFamily = CinemaSans,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp,
            )
            Text(
                text = if (currentConfig.isConnected) {
                    "Connecté à ${currentConfig.serverUrl} (${currentConfig.username})"
                } else {
                    "Reliez votre serveur Jellyfin"
                },
                color = CinemaColors.Ivory,
                fontSize = 21.sp,
                fontFamily = CinemaSerif,
                fontWeight = FontWeight.Bold,
            )

            if (currentConfig.isConnected) {
                Text(
                    text = "Bibliothèque en cache : $indexedCount œuvres indexées (démarrage instantané et mise à jour rapide à chaque ouverture). Les films reconnus ouvrent directement leur fiche dans l’application Jellyfin officielle.",
                    color = CinemaColors.EmeraldInk,
                    fontSize = 12.5.sp,
                    fontFamily = CinemaSans,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TvPillButton(
                        text = "Réindexer toute la bibliothèque",
                        onClick = { onResync(); onDismiss() },
                        accent = CinemaColors.EmeraldBg,
                        fontSize = 12.sp,
                        modifier = Modifier.focusRequester(firstFocus),
                    )
                    TvPillButton(
                        text = "Changer de compte",
                        onClick = { onDisconnect() },
                        fontSize = 12.sp,
                    )
                    TvPillButton(
                        text = "Fermer",
                        onClick = onDismiss,
                        fontSize = 12.sp,
                    )
                }
            } else {
                Text(
                    text = "Choisissez l’adresse de votre serveur (réseau maison recommandé sur la TV), puis cliquez sur « Code rapide » pour éviter de taper votre mot de passe à la télécommande.",
                    color = CinemaColors.InkSoft,
                    fontSize = 12.sp,
                    fontFamily = CinemaSans,
                )

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TvPillButton(
                        text = "Maison (192.168.1.10)",
                        onClick = { serverUrl = "http://192.168.1.10:8096" },
                        selected = serverUrl.contains("192.168.1.10"),
                        fontSize = 11.5.sp,
                    )
                    TvPillButton(
                        text = "Distant (90.79.180.41)",
                        onClick = { serverUrl = "http://90.79.180.41:8096" },
                        selected = serverUrl.contains("90.79.180.41"),
                        fontSize = 11.5.sp,
                    )
                }

                OutlinedTextField(
                    value = serverUrl,
                    onValueChange = { serverUrl = it },
                    label = { Text("Adresse du serveur Jellyfin") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (quickConnect != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(CinemaColors.GoldSoft)
                            .border(1.dp, CinemaColors.GoldBorder, RoundedCornerShape(8.dp))
                            .padding(16.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Ouvrez Jellyfin sur votre PC ou téléphone > Profil > Connexion rapide, et saisissez ce code :",
                                color = CinemaColors.Ivory,
                                fontSize = 12.5.sp,
                            )
                            Text(
                                text = quickConnect!!.code.chunked(3).joinToString(" "),
                                color = CinemaColors.Gold,
                                fontSize = 34.sp,
                                fontFamily = CinemaSerif,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 4.sp,
                            )
                            Text(
                                text = "En attente de validation automatique…",
                                color = CinemaColors.InkSoft,
                                fontSize = 11.5.sp,
                            )
                        }
                    }
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        TvPillButton(
                            text = if (busy) "Connexion…" else "Code rapide (6 chiffres)",
                            onClick = {
                                if (busy) return@TvPillButton
                                busy = true
                                statusMessage = ""
                                scope.launch {
                                    runCatching { jellyfinClient.initiateQuickConnect(serverUrl) }
                                        .onSuccess { qc ->
                                            quickConnect = qc
                                            isError = false
                                        }
                                        .onFailure { err ->
                                            isError = true
                                            statusMessage = "Code rapide indisponible (${err.message ?: "erreur"}). Utilisez identifiant et mot de passe ci-dessous."
                                        }
                                    busy = false
                                }
                            },
                            accent = CinemaColors.EmeraldBg,
                            fontSize = 12.5.sp,
                            horizontalPadding = 16.dp,
                            verticalPadding = 9.dp,
                            modifier = Modifier.focusRequester(firstFocus),
                        )
                        TvPillButton(
                            text = "Fermer",
                            onClick = onDismiss,
                            fontSize = 12.sp,
                            horizontalPadding = 14.dp,
                            verticalPadding = 9.dp,
                        )
                    }

                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Ou par identifiant et mot de passe :",
                        color = CinemaColors.Muted,
                        fontSize = 11.5.sp,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = { Text("Utilisateur Jellyfin") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Mot de passe") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            colors = fieldColors,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    TvPillButton(
                        text = "Se connecter",
                        onClick = {
                            if (busy || username.isBlank()) return@TvPillButton
                            busy = true
                            statusMessage = ""
                            scope.launch {
                                runCatching { jellyfinClient.loginWithPassword(serverUrl, username, password) }
                                    .onSuccess { cfg ->
                                        isError = false
                                        onConnected(cfg)
                                    }
                                    .onFailure { err ->
                                        isError = true
                                        statusMessage = "Échec de connexion : ${err.message ?: "vérifiez l’adresse et le mot de passe"}"
                                    }
                                busy = false
                            }
                        },
                        accent = CinemaColors.GoldSoft,
                        fontSize = 12.sp,
                    )
                }

                if (statusMessage.isNotBlank()) {
                    Text(
                        text = statusMessage,
                        color = if (isError) CinemaColors.AmberInk else CinemaColors.EmeraldInk,
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }
}
