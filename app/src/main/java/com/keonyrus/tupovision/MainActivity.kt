package com.keonyrus.tupovision

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meta.wearable.dat.core.Wearables
import com.meta.wearable.dat.core.types.Permission
import com.meta.wearable.dat.core.types.PermissionStatus
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val Accent = Color(0xFFD97757)
private val Warning = Color(0xFFFFB454)

class MainActivity : ComponentActivity() {

  private val androidPermissions =
      registerForActivityResult(RequestMultiplePermissions()) { Engine.refreshEnvironment() }

  // Camera access on the glasses is granted in the Meta AI app, which this launcher opens.
  // Kept outside this screen: Android may recreate it while Meta AI is in front, and the answer
  // must still reach the request that is waiting for it.
  companion object {
    private val permissionMutex = Mutex()
    private var permissionContinuation: CancellableContinuation<PermissionStatus>? = null
  }

  private val wearablesPermission =
      registerForActivityResult(Wearables.RequestPermissionContract()) { result ->
        val status = result.getOrDefault(PermissionStatus.Denied)
        permissionContinuation?.resume(status)
        permissionContinuation = null
      }

  private suspend fun requestWearablesPermission(permission: Permission): PermissionStatus =
      permissionMutex.withLock {
        suspendCancellableCoroutine { continuation ->
          permissionContinuation = continuation
          continuation.invokeOnCancellation { permissionContinuation = null }
          wearablesPermission.launch(permission)
        }
      }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      val state by Engine.state.collectAsStateWithLifecycle()
      MaterialTheme(colorScheme = darkColorScheme(primary = Accent, onPrimary = Color.Black)) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
          Screen(
              state = state,
              onGrantPermissions = ::requestAndroidPermissions,
              onInstallMetaAi = ::openMetaAiInStore,
              onRegister = { Engine.register(this) },
              onUnregister = { Engine.unregister(this) },
              onStart = { Engine.start(::requestWearablesPermission) },
              onCopyLog = ::copyLog,
              onShareLog = ::shareLog,
              onNotificationAccess = ::openNotificationAccess,
          )
        }
      }
    }
  }

  override fun onResume() {
    super.onResume()
    Engine.refreshEnvironment()
    Engine.rearmStandby()
    Engine.checkForUpdate(manual = false)
    Engine.loadVoices()
  }

  private fun requestAndroidPermissions() {
    val wanted = ArrayList<String>()
    wanted.addAll(Engine.REQUIRED_PERMISSIONS)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      wanted.add(Manifest.permission.POST_NOTIFICATIONS)
    }
    androidPermissions.launch(wanted.toTypedArray())
  }

  private fun openMetaAiInStore() {
    val page = "details?id=com.facebook.stella"
    try {
      startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://$page")))
    } catch (e: Exception) {
      startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/$page")))
    }
  }

  private fun openNotificationAccess() {
    runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
  }

  private fun copyLog() {
    val clipboard = getSystemService(ClipboardManager::class.java)
    clipboard.setPrimaryClip(
        ClipData.newPlainText("Journal Lunettes Claude", Engine.journalForSharing()),
    )
  }

  private fun shareLog() {
    val send =
        Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "Journal Lunettes Claude")
            .putExtra(Intent.EXTRA_TEXT, Engine.journalForSharing())
    startActivity(Intent.createChooser(send, "Envoyer le journal"))
  }
}

@Composable
private fun Screen(
    state: UiState,
    onGrantPermissions: () -> Unit,
    onInstallMetaAi: () -> Unit,
    onRegister: () -> Unit,
    onUnregister: () -> Unit,
    onStart: () -> Unit,
    onCopyLog: () -> Unit,
    onShareLog: () -> Unit,
    onNotificationAccess: () -> Unit,
) {
  Column(
      modifier =
          Modifier.fillMaxSize()
              .safeDrawingPadding()
              .verticalScroll(rememberScrollState())
              .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Text("Lunettes Claude", style = MaterialTheme.typography.headlineSmall)
    Text("Version ${state.version}", style = MaterialTheme.typography.bodySmall)

    val error = state.error
    if (error != null) {
      Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(error, color = Warning)
          TextButton(onClick = { Engine.clearError() }) { Text("OK") }
        }
      }
    }

    UpdateSection(state)
    ConversationSection(state, onStart)
    DiagnosticSection(state)
    GlassesSection(state, onGrantPermissions, onInstallMetaAi, onRegister, onUnregister)
    ClaudeSection(state)
    LiveSection(state)
    StandbySection(state, onNotificationAccess)
    SettingsSection(state)
    LogSection(state, onCopyLog, onShareLog)
  }
}

@Composable
private fun UpdateSection(state: UiState) {
  val context = androidx.compose.ui.platform.LocalContext.current
  if (state.updateBuild > 0) {
    Card(modifier = Modifier.fillMaxWidth()) {
      Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(state.updateText, color = Accent, style = MaterialTheme.typography.titleMedium)
        Button(
            onClick = { Engine.installUpdate(context) },
            enabled = !state.updating,
            modifier = Modifier.fillMaxWidth(),
        ) {
          Text("Mettre à jour")
        }
        Text(
            "Ta clé, tes réglages et l'accès caméra sont conservés.",
            style = MaterialTheme.typography.bodySmall,
        )
      }
    }
  } else {
    Row(verticalAlignment = Alignment.CenterVertically) {
      TextButton(onClick = { Engine.checkForUpdate(manual = true) }) {
        Text("Rechercher une mise à jour")
      }
      if (state.updateText.isNotEmpty()) {
        Text(state.updateText, style = MaterialTheme.typography.bodySmall)
      }
    }
  }
}

@Composable
private fun DiagnosticSection(state: UiState) {
  Section("Diagnostic") {
    OutlinedButton(
        onClick = { Engine.testClaude() },
        enabled = state.signedIn && !state.testing,
    ) {
      Text("Tester Claude")
    }
    Text(
        "Envoie une question test sans les lunettes et lit la réponse à voix haute : vérifie " +
            "la clé, le plafond Anthropic et la voix.",
        style = MaterialTheme.typography.bodySmall,
    )
    if (state.testResult.isNotEmpty()) {
      Text(state.testResult, color = if (state.testResult.startsWith("Test réussi")) Accent else Warning)
    }
  }
}

@Composable
private fun ConversationSection(state: UiState, onStart: () -> Unit) {
  val ready = state.signedIn && state.registered && state.permissionsGranted
  Section("Conversation") {
    Button(
        onClick = { if (state.running) Engine.stop() else onStart() },
        enabled = state.running || ready,
        modifier = Modifier.fillMaxWidth().height(56.dp),
    ) {
      Text(if (state.running) "Arrêter" else "Démarrer la conversation")
    }
    if (!ready && !state.running) {
      Text(
          "Termine d'abord les étapes ci-dessous : autorisations, liaison des lunettes et clé " +
              "API Claude.",
          style = MaterialTheme.typography.bodySmall,
      )
    }
    Text(state.phase.label, style = MaterialTheme.typography.titleMedium, color = Accent)
    if (state.wakeWord.isNotBlank()) {
      Text(
          "Mot d'appel actif : « ${state.wakeWord.trim()} », exigé pour la première question " +
              "seulement. Vide le champ dans les Réglages pour ne plus l'exiger.",
          style = MaterialTheme.typography.bodySmall,
          color = Warning,
      )
    }
    if (state.partial.isNotEmpty()) Text("… ${state.partial}")
    if (state.question.isNotEmpty()) Text("Toi : ${state.question}")
    if (state.answer.isNotEmpty()) Text("Claude : ${state.answer}")
    val latency = state.latencyMs
    if (latency != null) {
      Text(
          "Délai avant la réponse : %.1f s".format(latency / 1000.0),
          style = MaterialTheme.typography.bodySmall,
      )
    }
    val frame = state.frame
    if (frame != null) {
      Text("Ce que Claude a regardé :", style = MaterialTheme.typography.bodySmall)
      Image(
          bitmap = frame.asImageBitmap(),
          contentDescription = "Image de la caméra des lunettes",
          modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp),
          contentScale = ContentScale.Fit,
      )
    }
    if (state.running) {
      Text(
          "Session : ${state.sessionState} · flux : ${state.streamState} · " +
              "image : ${state.frameInfo}",
          style = MaterialTheme.typography.bodySmall,
      )
      Text(
          "Une touche sur la branche met en pause, une seconde reprend.",
          style = MaterialTheme.typography.bodySmall,
      )
    }
  }
}

@Composable
private fun GlassesSection(
    state: UiState,
    onGrantPermissions: () -> Unit,
    onInstallMetaAi: () -> Unit,
    onRegister: () -> Unit,
    onUnregister: () -> Unit,
) {
  Section("1. Lunettes") {
    StatusLine(state.permissionsGranted, "Autorisations : Bluetooth et micro")
    if (!state.permissionsGranted) {
      OutlinedButton(onClick = onGrantPermissions) { Text("Accorder les autorisations") }
    }
    StatusLine(state.metaInstalled, "App Meta AI installée")
    if (!state.metaInstalled) {
      OutlinedButton(onClick = onInstallMetaAi) { Text("Ouvrir Meta AI dans Google Play") }
    }
    Text(
        "Active d'abord le mode développeur dans Meta AI, lunettes portées et connectées : " +
            "Paramètres → Infos sur l'app, touche cinq fois le numéro de version, active le " +
            "mode développeur, puis Activer. Sur le même écran, touche Installer à côté de " +
            "Device Access Toolkit s'il n'est pas installé. Si Meta AI affiche « Erreur lors de " +
            "l'ouverture du lien », le mode développeur est coupé : désactive-le, réactive-le, " +
            "redémarre Meta AI et recommence la liaison.",
        style = MaterialTheme.typography.bodySmall,
    )
    StatusLine(state.registered, "App liée aux lunettes (${state.registration})")
    if (state.registered) {
      StatusLine(state.hasActiveDevice, "Lunettes connectées (appareils : ${state.deviceCount})")
      TextButton(onClick = onUnregister) { Text("Délier") }
    } else {
      OutlinedButton(onClick = onRegister, enabled = state.permissionsGranted) {
        Text("Lier les lunettes via Meta AI")
      }
    }
  }
}

@Composable
private fun ClaudeSection(state: UiState) {
  Section("2. Claude") {
    StatusLine(state.signedIn, "Clé API Claude enregistrée sur ce téléphone")
    if (state.signedIn) {
      TextButton(onClick = { Engine.clearClaudeKey() }) { Text("Supprimer la clé") }
    } else {
      var draft by remember { mutableStateOf("") }
      OutlinedTextField(
          value = draft,
          onValueChange = { draft = it },
          label = { Text("Clé de console.anthropic.com (sk-ant-…)") },
          singleLine = true,
          visualTransformation = PasswordVisualTransformation(),
          // A password field keeps the key out of keyboard suggestions and learning.
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
          modifier = Modifier.fillMaxWidth(),
      )
      Button(
          onClick = {
            Engine.setClaudeKey(draft)
            draft = ""
          },
          enabled = draft.isNotBlank(),
      ) {
        Text("Enregistrer la clé")
      }
      Text(
          "La clé est chiffrée sur ce téléphone et n'est envoyée qu'à api.anthropic.com. " +
              "Fixe aussi un plafond de dépenses mensuel dans la console Anthropic : c'est la " +
              "seule vraie garantie contre les mauvaises surprises.",
          style = MaterialTheme.typography.bodySmall,
      )
    }
    var expanded by remember { mutableStateOf(false) }
    Box {
      OutlinedButton(onClick = { expanded = true }, enabled = !state.running) {
        Text("Modèle : ${state.model}")
      }
      DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        state.models.forEach { id ->
          DropdownMenuItem(
              text = { Text(id) },
              onClick = {
                Engine.setModel(id)
                expanded = false
              },
          )
        }
      }
    }
    Text(
        "Haiku : rapide et le moins cher, suffisant pour l'usage courant. Sonnet : plus fin, " +
            "environ trois fois plus cher. Opus : le meilleur, nettement plus coûteux.",
        style = MaterialTheme.typography.bodySmall,
    )
    val budgetText = if (state.monthlyBudget > 0) " sur ${state.monthlyBudget} \$" else ""
    Text(
        "Ce mois-ci : %.2f \$".format(state.monthCost) + budgetText +
            " · ${state.monthQuestions} questions",
    )
    Text(
        "${state.monthInputTokens} jetons envoyés · ${state.monthOutputTokens} reçus. " +
            "Estimation calculée par l'app d'après les tarifs Anthropic.",
        style = MaterialTheme.typography.bodySmall,
    )
    NumberField(
        value = state.monthlyBudget,
        label = "Budget mensuel en dollars (0 = sans limite)",
        onChange = { Engine.setMonthlyBudget(it) },
    )
  }
}

@Composable
private fun LiveSection(state: UiState) {
  Section("Mode temps réel (Gemini Live)") {
    Text(
        "Conversation continue : Gemini t'entend et te parle en direct, regarde la vidéo de " +
            "la caméra en permanence et se laisse couper la parole. Idéal pour guider une tâche, " +
            "comme la cuisine. Remplace Claude tant qu'il est activé.",
        style = MaterialTheme.typography.bodySmall,
    )
    if (state.geminiKeySet) {
      SettingSwitch(
          title = "Utiliser Gemini Live",
          subtitle = "Désactivé : retour à Claude.",
          checked = state.liveMode,
          enabled = !state.running,
          onChange = { Engine.setLiveMode(it) },
      )
      var expanded by remember { mutableStateOf(false) }
      Box {
        OutlinedButton(onClick = { expanded = true }, enabled = !state.running) {
          Text("Modèle : ${state.liveModel}")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
          LIVE_MODELS.forEach { id ->
            DropdownMenuItem(
                text = { Text(id) },
                onClick = {
                  Engine.setLiveModel(id)
                  expanded = false
                },
            )
          }
        }
      }
      var visionOpen by remember { mutableStateOf(false) }
      val visions =
          listOf(
              0 to "Vision désactivée (son seulement)",
              1 to "Vision continue (la plus gourmande)",
              3 to "Une image toutes les 3 s",
              7 to "Une image toutes les 7 s",
              15 to "Une image toutes les 15 s",
          )
      Box {
        OutlinedButton(onClick = { visionOpen = true }, enabled = !state.running) {
          Text(visions.firstOrNull { it.first == state.liveVision }?.second ?: "Vision")
        }
        DropdownMenu(expanded = visionOpen, onDismissRequest = { visionOpen = false }) {
          visions.forEach { (value, label) ->
            DropdownMenuItem(
                text = { Text(label) },
                onClick = {
                  Engine.setLiveVision(value)
                  visionOpen = false
                },
            )
          }
        }
      }
      Text(
          "Entre deux images, la caméra est éteinte. Fin de conversation : « merci mon pote », " +
              "ou trois minutes sans parler. Si la connexion échoue, essaie le modèle suivant.",
          style = MaterialTheme.typography.bodySmall,
      )
      TextButton(onClick = { Engine.clearGeminiKey() }) { Text("Supprimer la clé Gemini") }
    } else {
      var draft by remember { mutableStateOf("") }
      OutlinedTextField(
          value = draft,
          onValueChange = { draft = it },
          label = { Text("Clé Gemini (aistudio.google.com)") },
          singleLine = true,
          visualTransformation = PasswordVisualTransformation(),
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
          modifier = Modifier.fillMaxWidth(),
      )
      Button(
          onClick = {
            Engine.setGeminiKey(draft)
            draft = ""
          },
          enabled = draft.isNotBlank(),
      ) {
        Text("Enregistrer la clé Gemini")
      }
    }
  }
}

@Composable
private fun StandbySection(state: UiState, onNotificationAccess: () -> Unit) {
  Section("3. Déclenchement depuis les lunettes") {
    SettingSwitch(
        title = "Veille",
        subtitle =
            "Démarre et arrête la conversation depuis les lunettes. Dans Meta AI, attribue " +
                "l'appui long à « Musique » (Spotify). Quand Spotify démarre alors que le " +
                "téléphone est verrouillé ou écran éteint, l'app coupe la musique et lance " +
                "la conversation. « Hey Meta, mets de la musique » devrait avoir le même effet. " +
                "La musique lancée téléphone en main, ou dans la voiture, n'est pas touchée. " +
                "À activer lunettes sur le nez." +
                if (state.standbyAudio.isNotEmpty()) "\nSuit : ${state.standbyAudio}" else "",
        checked = state.standby,
        enabled = true,
        onChange = { Engine.setStandby(it) },
    )
    SettingSwitch(
        title = "Déclencher aussi écran allumé",
        subtitle =
            "Le geste ou « Hey Meta, mets de la musique » lance Claude même si tu utilises le " +
                "téléphone. En contrepartie, toute musique Spotify envoyée vers les lunettes " +
                "lancera Claude tant que la veille est active.",
        checked = state.triggerScreenOn,
        enabled = true,
        onChange = { Engine.setTriggerScreenOn(it) },
    )
    if (!state.mediaAccess) {
      OutlinedButton(onClick = onNotificationAccess) { Text("Accorder l'accès aux notifications") }
      Text(
          "Android n'indique quelle app joue de la musique qu'avec cet accès. L'app ne lit " +
              "aucune notification. Si l'interrupteur est grisé, ouvre d'abord Paramètres → " +
              "Applications → Lunettes Claude → ⋮ → Autoriser les paramètres restreints.",
          style = MaterialTheme.typography.bodySmall,
      )
    }
    OutlinedTextField(
        value = state.triggerPackage,
        onValueChange = { Engine.setTriggerPackage(it.trim()) },
        label = { Text("App de musique déclencheuse (paquet)") },
        supportingText = { Text("Spotify : com.spotify.music. À changer veille coupée.") },
        singleLine = true,
        enabled = !state.standby,
        modifier = Modifier.fillMaxWidth(),
    )
    NumberField(
        value = state.idleSeconds,
        label = "Arrêt automatique après X secondes sans question (0 = jamais)",
        onChange = { Engine.setIdleSeconds(it) },
    )
  }
}

@Composable
private fun SettingsSection(state: UiState) {
  Section("Réglages") {
    Text(
        "À modifier conversation arrêtée ; ils s'appliquent au démarrage suivant.",
        style = MaterialTheme.typography.bodySmall,
    )
    SettingSwitch(
        title = "Micro des lunettes",
        subtitle = "À couper si les lunettes entendent moins bien que le téléphone.",
        checked = state.glassesMic,
        enabled = !state.running,
        onChange = { Engine.setGlassesMic(it) },
    )
    SettingSwitch(
        title = "Photo plutôt qu'image vidéo",
        subtitle =
            "Quand Claude regarde : plus nette pour lire un petit texte ou une étiquette, mais " +
                "plus lente.",
        checked = state.photoMode,
        enabled = !state.running,
        onChange = { Engine.setPhotoMode(it) },
    )
    TranslateSettings(state)
    VoiceSettings(state)
    OutlinedTextField(
        value = state.language,
        onValueChange = { Engine.setLanguage(it.trim()) },
        label = { Text("Langue de la voix") },
        supportingText = { Text("Reconnaissance et synthèse vocale : fr-FR, en-US, ko-KR…") },
        singleLine = true,
        enabled = !state.running,
        modifier = Modifier.fillMaxWidth(),
    )
  }
}

@Composable
private fun TranslateSettings(state: UiState) {
  SettingSwitch(
      title = "Mode traduction",
      subtitle =
          "L'app écoute dans la langue de ton interlocuteur et te lit la traduction en " +
              "français (Claude Sonnet). Le moteur Google doit avoir cette langue installée : " +
              "Speech Services by Google → Langues.",
      checked = state.translateMode,
      enabled = true,
      onChange = { Engine.setTranslateMode(it) },
  )
  if (state.translateMode) {
    var expanded by remember { mutableStateOf(false) }
    val languages =
        listOf(
            "ko-KR" to "Coréen",
            "en-US" to "Anglais",
            "ja-JP" to "Japonais",
            "zh-CN" to "Chinois (mandarin)",
            "es-ES" to "Espagnol",
            "de-DE" to "Allemand",
            "it-IT" to "Italien",
            "pt-PT" to "Portugais",
            "ar-SA" to "Arabe",
        )
    val label =
        languages.firstOrNull { it.first == state.partnerLanguage }?.second ?: state.partnerLanguage
    Box {
      OutlinedButton(onClick = { expanded = true }, enabled = !state.running) {
        Text("Langue de l'interlocuteur : $label")
      }
      DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        languages.forEach { (tag, name) ->
          DropdownMenuItem(
              text = { Text(name) },
              onClick = {
                Engine.setPartnerLanguage(tag)
                expanded = false
              },
          )
        }
      }
    }
  }
}

@Composable
private fun VoiceSettings(state: UiState) {
  var expanded by remember { mutableStateOf(false) }
  val current =
      state.voices.firstOrNull { it.first == state.voiceName }?.second ?: "Voix par défaut"
  Text("Voix de Claude", style = MaterialTheme.typography.titleSmall)
  Box {
    OutlinedButton(onClick = { expanded = true }) { Text(current) }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
      DropdownMenuItem(
          text = { Text("Voix par défaut") },
          onClick = {
            Engine.setVoice("")
            expanded = false
          },
      )
      state.voices.forEach { (name, label) ->
        DropdownMenuItem(
            text = { Text(label) },
            onClick = {
              Engine.setVoice(name)
              expanded = false
            },
        )
      }
    }
  }
  Text("Vitesse : %.1f×".format(state.speechRate), style = MaterialTheme.typography.bodySmall)
  androidx.compose.material3.Slider(
      value = state.speechRate,
      onValueChange = { Engine.setSpeechRate((it * 10).toInt() / 10f) },
      valueRange = 0.6f..1.8f,
      steps = 11,
  )
  OutlinedButton(onClick = { Engine.previewVoice() }) { Text("Écouter") }
  Text(
      "S'applique à la prochaine conversation. D'autres voix s'installent dans les paramètres " +
          "Android, rubrique Synthèse vocale.",
      style = MaterialTheme.typography.bodySmall,
  )
}

@Composable
private fun NumberField(value: Int, label: String, onChange: (Int) -> Unit) {
  var draft by remember(value) { mutableStateOf(value.toString()) }
  OutlinedTextField(
      value = draft,
      onValueChange = { text ->
        draft = text.filter { it.isDigit() }.take(6)
        draft.toIntOrNull()?.let(onChange)
      },
      label = { Text(label) },
      singleLine = true,
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
      modifier = Modifier.fillMaxWidth(),
  )
}

@Composable
private fun LogSection(state: UiState, onCopyLog: () -> Unit, onShareLog: () -> Unit) {
  Section("Journal") {
    Button(onClick = onShareLog) { Text("Envoyer le journal") }
    TextButton(onClick = onCopyLog) { Text("Copier le journal") }
    Text(
        "Le journal est conservé même si l'app se ferme ou plante. « Envoyer » ouvre le menu de " +
            "partage : mail, WhatsApp, ou colle-le dans la conversation avec Claude.",
        style = MaterialTheme.typography.bodySmall,
    )
    Text(
        state.log.takeLast(60).joinToString("\n"),
        fontFamily = FontFamily.Monospace,
        fontSize = 11.sp,
        lineHeight = 15.sp,
    )
  }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
  Card(modifier = Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text(title, style = MaterialTheme.typography.titleMedium)
      content()
    }
  }
}

@Composable
private fun StatusLine(ok: Boolean, text: String) {
  Text(
      (if (ok) "✓ " else "○ ") + text,
      color = if (ok) Accent else MaterialTheme.colorScheme.onSurfaceVariant,
  )
}

@Composable
private fun SettingSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
  Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
      Text(title)
      Text(subtitle, style = MaterialTheme.typography.bodySmall)
    }
    Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
  }
}
