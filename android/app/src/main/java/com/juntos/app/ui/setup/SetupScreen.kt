package com.juntos.app.ui.setup

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.juntos.app.data.JuntosRepository
import com.juntos.app.push.FcmRegistrar
import com.juntos.app.ui.components.GlassCard
import com.juntos.app.ui.components.JuntosButton
import com.juntos.app.ui.theme.GlassTokens
import com.juntos.app.ui.theme.Terracotta
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.launch

@Composable
fun SetupScreen(
    repository: JuntosRepository,
    onConnected: () -> Unit,
    initialServerUrl: String = "",
) {
    var step by remember { mutableIntStateOf(1) }
    var serverUrl by remember { mutableStateOf(initialServerUrl) }
    var discoveredNames by remember { mutableStateOf(emptyList<String>()) }
    var selectedName by remember { mutableStateOf("") }
    var manualName by remember { mutableStateOf("") }
    var manualNameEntry by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var isConnecting by remember { mutableStateOf(false) }
    var isLoggingIn by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val hazeState = remember { HazeState() }

    val trimmedServerUrl = serverUrl.trim().trimEnd('/')
    val useNameList = discoveredNames.isNotEmpty() && !manualNameEntry
    val effectiveName = if (useNameList) selectedName else manualName.trim()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // Fondo atmosférico cálido para que el cristal translúcido tenga profundidad
        Box(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(state = hazeState),
        ) {
            Box(
                modifier = Modifier
                    .size(340.dp)
                    .align(Alignment.TopCenter)
                    .offset(y = (-60).dp)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                Terracotta.copy(alpha = 0.24f),
                                Color.Transparent,
                            ),
                        ),
                    ),
            )
            Box(
                modifier = Modifier
                    .size(280.dp)
                    .align(Alignment.BottomEnd)
                    .offset(x = 80.dp, y = 80.dp)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                Terracotta.copy(alpha = 0.14f),
                                Color.Transparent,
                            ),
                        ),
                    ),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Emblema coherente con el icono de la app (círculo terracota)
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(Terracotta.copy(alpha = 0.22f))
                    .border(3.dp, Terracotta, CircleShape),
            )
            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "Juntos",
                style = MaterialTheme.typography.displayLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Vuestro álbum privado",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(28.dp))

            val cardShape = RoundedCornerShape(GlassTokens.SheetCornerRadius)
            GlassCard(
                hazeState = hazeState,
                modifier = Modifier.fillMaxWidth(),
                shape = cardShape,
            ) {
                if (step == 1) {
                    Text(
                        text = "Conecta con tu servidor",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )

                    OutlinedTextField(
                        value = serverUrl,
                        onValueChange = {
                            serverUrl = it
                            errorMsg = null
                        },
                        label = { Text("URL del servidor") },
                        placeholder = { Text("https://juntos.tudominio.com") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    AnimatedVisibility(visible = errorMsg != null) {
                        Text(
                            text = errorMsg.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    JuntosButton(
                        text = "Continuar",
                        onClick = {
                            scope.launch {
                                isConnecting = true
                                errorMsg = null
                                try {
                                    val info = repository.fetchServerInfo(serverUrl)
                                    val names = info.users.map { it.name }
                                    discoveredNames = names
                                    selectedName = names.firstOrNull().orEmpty()
                                    manualName = ""
                                    manualNameEntry = names.isEmpty()
                                    step = 2
                                } catch (e: IllegalStateException) {
                                    errorMsg = e.message
                                        ?: "El servidor no corresponde a una instancia de Juntos"
                                } catch (_: Exception) {
                                    errorMsg = "No se pudo conectar con el servidor. Revisa la URL."
                                } finally {
                                    isConnecting = false
                                }
                            }
                        },
                        enabled = !isConnecting && trimmedServerUrl.isNotBlank(),
                        loading = isConnecting,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                    )
                } else {
                    Text(
                        text = "Inicia sesión",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = trimmedServerUrl,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        TextButton(
                            onClick = {
                                errorMsg = null
                                step = 1
                            },
                        ) {
                            Text(
                                text = "Cambiar servidor",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    if (useNameList) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                                .border(
                                    width = 1.dp,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = GlassTokens.BorderAlpha),
                                    shape = CircleShape,
                                )
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            discoveredNames.forEach { name ->
                                val isSelected = selectedName == name
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(CircleShape)
                                        .background(
                                            if (isSelected) Terracotta.copy(alpha = 0.90f)
                                            else Color.Transparent,
                                        )
                                        .clickable { selectedName = name }
                                        .padding(vertical = 12.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = name,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                                        else MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                        TextButton(
                            onClick = {
                                manualNameEntry = true
                                manualName = ""
                                errorMsg = null
                            },
                        ) {
                            Text(
                                text = "Escribir nombre a mano",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        OutlinedTextField(
                            value = manualName,
                            onValueChange = {
                                manualName = it
                                errorMsg = null
                            },
                            label = { Text("Tu nombre") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (discoveredNames.isNotEmpty()) {
                            TextButton(
                                onClick = {
                                    manualNameEntry = false
                                    errorMsg = null
                                },
                            ) {
                                Text(
                                    text = "Elegir de la lista",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = password,
                        onValueChange = {
                            password = it
                            errorMsg = null
                        },
                        label = { Text("Contraseña") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done,
                        ),
                        visualTransformation = PasswordVisualTransformation(),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    AnimatedVisibility(visible = errorMsg != null) {
                        Text(
                            text = errorMsg.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    JuntosButton(
                        text = "Entrar",
                        onClick = {
                            scope.launch {
                                isLoggingIn = true
                                errorMsg = null
                                try {
                                    repository.loginWithPassword(trimmedServerUrl, effectiveName, password)
                                    FcmRegistrar.syncTokenIfAvailable(repository)
                                    onConnected()
                                } catch (_: Exception) {
                                    errorMsg = "Contraseña incorrecta o servidor inaccesible"
                                } finally {
                                    isLoggingIn = false
                                }
                            }
                        },
                        enabled = !isLoggingIn && effectiveName.isNotBlank() && password.isNotBlank(),
                        loading = isLoggingIn,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                    )
                }
            }
        }
    }
}
