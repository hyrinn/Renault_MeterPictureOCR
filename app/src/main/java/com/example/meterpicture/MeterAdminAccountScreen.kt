package com.example.meterpicture

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private val accountAccess = Mutex()

@Composable
internal fun MeterAdminAccountScreen(onBack: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val store = remember(context) { MeterAdminAccountStore(context) }
    val scope = rememberCoroutineScope()
    var profile by remember { mutableStateOf<MeterAdminProfile?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var registering by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var notice by rememberSaveable { mutableStateOf<String?>(null) }
    var photoRevision by remember { mutableIntStateOf(0) }

    fun update(success: String, action: () -> Unit = {}) {
        if (busy) return
        busy = true
        message = ""
        scope.launch {
            try {
                profile = accountAccess.withLock {
                    withContext(Dispatchers.IO) {
                        action()
                        store.current()
                    }
                }
                loaded = true
                notice = success.takeIf { it.isNotEmpty() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (invalid: IllegalArgumentException) {
                message = invalid.message ?: "입력 내용을 확인하세요."
            } catch (_: Exception) {
                message = "계정 정보를 처리하지 못했습니다. 다시 시도하세요."
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(store) { update("") }
    BackHandler(onBack = onBack)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val current = profile
        if (uri != null && current != null) {
            update("프로필 사진을 저장했습니다.") { store.changePhoto(current.key, uri) }
            photoRevision++
        }
    }

    notice?.let { MeterAdminNotice("완료", it) { notice = null } }
    ScreenColumn {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("관리자 계정", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = onBack) { Text("뒤로") }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val current = profile
            if (loaded) {
                Text("이 기기에 저장되는 계정입니다.", style = MaterialTheme.typography.bodyMedium)
                if (current != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        key(photoRevision, busy) {
                            MeterPhoto(store.photo(current.key), Modifier.size(72.dp), "프로필 사진", thumbnail = true)
                        }
                        OutlinedButton(
                            onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            enabled = !busy
                        ) { Text("프로필 사진 변경") }
                    }
                }
                key(current, registering) {
                    var id by remember { mutableStateOf(current?.id.orEmpty()) }
                    var name by remember { mutableStateOf(current?.name.orEmpty()) }
                    var password by remember { mutableStateOf("") }
                    val editing = current != null || registering
                    OutlinedTextField(
                        id, { id = it }, Modifier.fillMaxWidth(),
                        enabled = !busy, label = { Text("아이디") }, singleLine = true
                    )
                    if (editing) {
                        OutlinedTextField(
                            name, { name = it }, Modifier.fillMaxWidth(),
                            enabled = !busy, label = { Text("이름") }, singleLine = true
                        )
                    }
                    OutlinedTextField(
                        password, { password = it }, Modifier.fillMaxWidth(),
                        enabled = !busy, label = { Text(if (current == null) "비밀번호" else "새 비밀번호") },
                        supportingText = if (current != null) ({ Text("비워 두면 기존 비밀번호를 사용합니다.") }) else null,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true
                    )
                    Button(
                        onClick = {
                            val enteredId = id.trim()
                            val enteredName = name.trim()
                            val enteredPassword = password
                            val notice = when {
                                current != null -> "프로필을 저장했습니다."
                                registering -> "가입을 완료했습니다."
                                else -> "로그인했습니다."
                            }
                            update(notice) {
                                if (editing) store.saveProfile(current?.key, enteredId, enteredName, enteredPassword)
                                else store.signIn(enteredId, enteredPassword)
                            }
                            password = ""
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (current != null) "프로필 저장" else if (registering) "가입하기" else "로그인") }
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            message = ""
                            if (current != null) {
                                registering = false
                                update("로그아웃했습니다.") { store.signOut() }
                            } else {
                                registering = !registering
                            }
                        }
                    ) { Text(if (current != null) "로그아웃" else if (registering) "로그인으로 돌아가기" else "회원가입") }
                }
            } else if (!busy && message.isNotEmpty()) {
                OutlinedButton(onClick = { update("") }) { Text("다시 시도") }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (message.isNotEmpty()) Text(message)
        }
    }
}
