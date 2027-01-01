package com.nuvora.app

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.util.Base64
import org.json.JSONObject
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.nuvora.app.data.Account
import com.nuvora.app.data.ApiClient
import com.nuvora.app.data.AuthRepository
import com.nuvora.app.data.ChannelChat
import com.nuvora.app.data.ChannelSearchResponse
import com.nuvora.app.data.Conversation
import com.nuvora.app.data.DeliveryReceipt
import com.nuvora.app.data.GroupChat
import com.nuvora.app.data.GroupSearchResponse
import com.nuvora.app.data.LocalMessage
import com.nuvora.app.data.NativeRepository
import com.nuvora.app.data.NativeGroupMember
import com.nuvora.app.data.NotificationItem
import com.nuvora.app.data.SessionStore
import com.nuvora.app.data.StoredSession
import com.nuvora.app.data.UserProfile
import com.nuvora.app.workers.NativeSyncWorker
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import android.content.pm.PackageManager
import retrofit2.HttpException

private val Midnight = Color(0xFF030624)
private val ElectricBlue = Color(0xFF2F9BFF)
private val ElectricViolet = Color(0xFF7C3AED)
private val IceWhite = Color(0xFFEAF0FF)
private val SecondaryText = Color(0xFFA6B5D8)
private val Panel = Color(0xFF10163A)
private val PanelLight = Color(0xFF1A2150)
private val OnlineGreen = Color(0xFF42D6A4)
private val ErrorRed = Color(0xFFFF858C)
private val CallingCodes = listOf(
    "+1" to "North America",
    "+20" to "Egypt",
    "+27" to "South Africa",
    "+30" to "Greece",
    "+31" to "Netherlands",
    "+32" to "Belgium",
    "+33" to "France",
    "+34" to "Spain",
    "+36" to "Hungary",
    "+39" to "Italy",
    "+40" to "Romania",
    "+41" to "Switzerland",
    "+43" to "Austria",
    "+44" to "United Kingdom",
    "+45" to "Denmark",
    "+46" to "Sweden",
    "+47" to "Norway",
    "+48" to "Poland",
    "+49" to "Germany",
    "+51" to "Peru",
    "+52" to "Mexico",
    "+54" to "Argentina",
    "+55" to "Brazil",
    "+56" to "Chile",
    "+57" to "Colombia",
    "+60" to "Malaysia",
    "+61" to "Australia",
    "+62" to "Indonesia",
    "+63" to "Philippines",
    "+64" to "New Zealand",
    "+65" to "Singapore",
    "+66" to "Thailand",
    "+7" to "Russia / Kazakhstan",
    "+81" to "Japan",
    "+82" to "South Korea",
    "+84" to "Vietnam",
    "+86" to "China",
    "+90" to "Turkey",
    "+91" to "India",
    "+92" to "Pakistan",
    "+93" to "Afghanistan",
    "+94" to "Sri Lanka",
    "+95" to "Myanmar",
    "+212" to "Morocco",
    "+213" to "Algeria",
    "+216" to "Tunisia",
    "+234" to "Nigeria",
    "+251" to "Ethiopia",
    "+254" to "Kenya",
    "+255" to "Tanzania",
    "+256" to "Uganda",
    "+260" to "Zambia",
    "+263" to "Zimbabwe",
    "+351" to "Portugal",
    "+353" to "Ireland",
    "+358" to "Finland",
    "+380" to "Ukraine",
    "+420" to "Czechia",
    "+852" to "Hong Kong",
    "+880" to "Bangladesh",
    "+966" to "Saudi Arabia",
    "+971" to "United Arab Emirates",
    "+972" to "Israel",
    "+973" to "Bahrain",
    "+974" to "Qatar",
    "+975" to "Bhutan",
    "+976" to "Mongolia",
    "+977" to "Nepal",
).sortedByDescending { it.first.length }

private fun countryForPhone(phone: String): String {
    if (!phone.startsWith("+")) return "Include + and your country calling code"
    val prefix = CallingCodes.firstOrNull { (code, _) -> phone.startsWith(code) }
    if (prefix?.first == "+1") return "Region detected: North American Numbering Plan (+1)"
    return prefix?.let { "Country/region detected: ${it.second} (${it.first})" }
        ?: "Country calling code not recognized"
}

class MainActivity : ComponentActivity() {
    private val accountViewModel: AccountViewModel by viewModels {
        AccountViewModel.Factory(applicationContext)
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        intent.data?.let { JoinLink.from(it.toString()) }
    }

    override fun onStart() {
        super.onStart()
        Notify.foreground = true
        Privacy.start(this)
    }

    override fun onStop() {
        if (!isChangingConfigurations) { Privacy.stop(); Notify.foreground = false }
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(8, 13, 35)
        window.navigationBarColor = android.graphics.Color.rgb(8, 13, 35)
        Prefs.load(applicationContext)
        if (android.os.Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 7)
        intent?.data?.let { JoinLink.from(it.toString()) }
        setContent {
            MaterialTheme(
                colorScheme = androidx.compose.material3.darkColorScheme(
                    primary = Blue, onPrimary = Color.White, secondary = Violet, background = Midnight,
                    surface = Color(0xFF10163A), surfaceContainer = Color(0xFF10163A), onSurface = Color(0xFFEAF0FF),
                    onBackground = Color(0xFFEAF0FF), onSurfaceVariant = Color(0xFFA6B5D8),
                ),
            ) {
                Surface(Modifier.fillMaxSize(), color = Midnight) {
                    NuvoraApp(accountViewModel)
                    LockGate()
                }
            }
        }
    }
}

private val Drafts = mutableMapOf<String, String>()

data class AppState(
    val previews: Map<String, String> = emptyMap(),
    val unread: Map<String, Int> = emptyMap(),
    val loading: Boolean = true,
    val busy: Boolean = false,
    val session: StoredSession? = null,
    val profile: UserProfile? = null,
    val conversations: List<Conversation> = emptyList(),
    val contacts: List<UserProfile> = emptyList(),
    val matchedContacts: List<UserProfile> = emptyList(),
    val messages: List<LocalMessage> = emptyList(),
    val groups: List<GroupChat> = emptyList(),
    val channels: List<ChannelChat> = emptyList(),
    val discoveredChannels: List<ChannelSearchResponse> = emptyList(),
    val activeGroup: GroupChat? = null,
    val activeChannel: ChannelChat? = null,
    val groupParticipants: List<NativeGroupMember> = emptyList(),
    val discoveredGroups: List<GroupSearchResponse> = emptyList(),
    val notifications: List<NotificationItem> = emptyList(),
    val contact: UserProfile? = null,
    val contactKeyVerified: Boolean = false,
    val privacyVisible: Boolean = true,
    val encryptionReady: Boolean = false,
    val connection: String = "Connecting",
    val error: String? = null,
    val notice: String? = null,
    val groupPhotoBase64: String? = null,
    val groupPhotoType: String? = null,
    val selectedMembers: List<UserProfile> = emptyList(),
)

class AccountViewModel(private val context: Context) : ViewModel() {
    private val auth = ApiClient.create(SessionStore(context))
    private val mutableState = MutableStateFlow(AppState())
    val state: StateFlow<AppState> = mutableState.asStateFlow()
    private var repository: NativeRepository? = null
    private var syncJob: Job? = null
    private var messageObserver: Job? = null
    private var activeConversation: String? = null

    init {
        viewModelScope.launch {
            try {
                val saved = auth.restoreSession()
                if (saved == null) {
                    mutableState.value = AppState(loading = false, connection = "Signed out")
                } else {
                    activateSession(saved, showLoading = true)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutableState.value = AppState(
                    loading = false,
                    connection = "Signed out",
                    error = error.message ?: "Could not restore the saved session.",
                )
            }
        }
    }

    fun signIn(phoneNumber: String, email: String, password: String) = authenticate {
        auth.login(phoneNumber.trim(), email.trim(), password)
    }

    fun upgradeLegacyAccount(username: String, phoneNumber: String, email: String, password: String) = authenticate {
        auth.upgradeLegacyAccount(username.trim(), phoneNumber.trim(), email.trim(), password)
    }

    fun register(
        username: String,
        nickname: String,
        phoneNumber: String,
        email: String,
        password: String,
        accepted: Boolean,
    ) = authenticate {
        require(accepted) { "Accept the Terms, Privacy Policy, and Community Guidelines to continue." }
        auth.register(username.trim(), nickname.trim(), phoneNumber.trim(), email.trim(), password, accepted)
    }

    fun requestRecovery(phoneNumber: String, email: String, username: String) = perform {
        auth.requestRecovery(phoneNumber.trim(), email.trim(), username.trim().ifEmpty { null })
        mutableState.value = mutableState.value.copy(
            notice = "If the account exists, your recovery request has been sent for review.",
        )
    }

    fun resetPassword(phoneNumber: String, email: String, code: String, password: String) = authenticate {
        auth.resetPassword(phoneNumber.trim(), email.trim(), code.trim(), password)
    }

    fun findDeviceContacts() = perform {
        check(context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            "Allow Contacts access to find people already using NUVORA."
        }
        val numbers = LinkedHashSet<String>()
        var scanned = 0
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
            null,
            null,
            null,
        )?.use { cursor ->
            val numberColumn = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (cursor.moveToNext() && numbers.size < 250 && scanned < 5000) {
                scanned += 1
                val normalized = normalizeInternationalPhone(cursor.getString(numberColumn))
                if (normalized != null) numbers.add(normalized)
            }
        }
        val matches = requireRepository().matchContacts(numbers.toList())
        mutableState.value = mutableState.value.copy(
            matchedContacts = matches,
            notice = if (matches.isEmpty()) {
                "No NUVORA users were found in the first 250 international phone numbers."
            } else {
                "Found ${matches.size} NUVORA contact${if (matches.size == 1) "" else "s"}."
            },
        )
    }

    fun readAll() = perform {
        val repo = requireRepository()
        state.value.conversations.forEach { repo.markConversationRead(it.id) }
    }

    fun refresh() = perform {
        val repo = requireRepository()
        val conversations = repo.conversations()
        val profile = repo.profile()
        val groups = repo.groups()
        mutableState.value = mutableState.value.copy(
            conversations = conversations,
            profile = profile,
            groups = groups,
            connection = "Connected",
            error = null,
        )
    }

    fun loadContact(username: String) = perform {
        val contact = requireRepository().searchUser(username)
        val existing = mutableState.value.contacts.filterNot { it.id == contact.id }
        mutableState.value = mutableState.value.copy(
            contact = contact,
            contacts = existing + contact,
            notice = null,
        )
    }

    fun openConversation(userId: String, nickname: String? = null) = perform {
        val repo = requireRepository()
        val loaded = repo.loadContact(userId)
        val contact = UserProfile(
            id = loaded.id,
            username = loaded.username,
            nickname = nickname ?: loaded.nickname,
            photoUrl = loaded.photoUrl,
            online = loaded.online,
            lastSeenAt = loaded.lastSeenAt,
            encryptionFingerprint = loaded.publicKey?.let {
                com.nuvora.app.data.NativeCrypto(state.value.session?.id ?: "").fingerprint(it)
            },
        )
        mutableState.value = mutableState.value.copy(
            contact = contact,
            contactKeyVerified = loaded.publicKey != null &&
                loaded.trustedPublicKeyFingerprint == contact.encryptionFingerprint,
            error = null,
        )
        activeConversation = userId
        messageObserver?.cancel()
        messageObserver = viewModelScope.launch {
            repo.observeMessages(userId).collect { messages ->
                mutableState.value = mutableState.value.copy(messages = messages)
            }
        }
        repo.markConversationRead(userId)
    }

    fun openGroup(groupId: String) = perform {
        val repo = requireRepository()
        val group = repo.groups().firstOrNull { it.id == groupId }
            ?: error("You are no longer a member of this group.")
        val members = repo.groupMembers(groupId)
        mutableState.value = mutableState.value.copy(
            activeGroup = group,
            groupParticipants = members,
            contact = null,
            contactKeyVerified = false,
            messages = emptyList(),
            error = null,
        )
        activeConversation = groupId
        messageObserver?.cancel()
        messageObserver = viewModelScope.launch {
            repo.observeMessages(groupId).collect { messages ->
                mutableState.value = mutableState.value.copy(messages = messages)
            }
        }
        repo.markConversationRead(groupId)
    }

    fun openChannel(channelId: String) = perform {
        val repo = requireRepository()
        val channel = repo.channels().firstOrNull { it.id == channelId }
            ?: error("You are no longer subscribed to this channel.")
        val members = repo.channelMembers(channelId)
        mutableState.value = mutableState.value.copy(
            activeGroup = GroupChat(
                id = channel.id,
                name = channel.name,
                ownerId = channel.ownerId,
                memberCount = channel.subscriberCount,
            ),
            activeChannel = channel,
            groupParticipants = members,
            contact = null,
            contactKeyVerified = false,
            messages = emptyList(),
            error = null,
        )
        activeConversation = channelId
        messageObserver?.cancel()
        messageObserver = viewModelScope.launch {
            repo.observeMessages(channelId).collect { messages ->
                mutableState.value = mutableState.value.copy(messages = messages)
            }
        }
        repo.markConversationRead(channelId)
    }

    fun closeConversation() {
        activeConversation = null
        messageObserver?.cancel()
        mutableState.value = mutableState.value.copy(
            contact = null,
            contactKeyVerified = false,
            activeGroup = null,
            activeChannel = null,
            groupParticipants = emptyList(),
            messages = emptyList(),
        )
    }

    fun sendMessage(userId: String, text: String) = perform {
        val notice = requireRepository().sendMessage(userId, text)
        mutableState.value = mutableState.value.copy(notice = notice, error = null)
        syncOnce()
    }

    fun sendGroupMessage(groupId: String, text: String) = perform {
        val notice = requireRepository().sendGroupMessage(
            groupId,
            text,
            mutableState.value.groupParticipants,
        )
        mutableState.value = mutableState.value.copy(notice = notice, error = null)
        syncOnce()
    }

    fun sendChannelMessage(channelId: String, text: String) = perform {
        val current = mutableState.value
        val channel = current.activeChannel
            ?: error("Open a subscribed channel before publishing.")
        val notice = requireRepository().sendChannelMessage(
            channelId,
            text,
            current.groupParticipants,
            channel.role == "owner" || channel.role == "admin",
        )
        mutableState.value = mutableState.value.copy(notice = notice, error = null)
        syncOnce()
    }

    fun loadChannels() = perform {
        mutableState.value = mutableState.value.copy(channels = requireRepository().channels())
    }

    fun searchChannels(query: String) = perform {
        if (query.trim().length < 2) {
            mutableState.value = mutableState.value.copy(discoveredChannels = emptyList())
        } else {
            mutableState.value = mutableState.value.copy(
                discoveredChannels = requireRepository().searchChannels(query.trim()),
            )
        }
    }

    fun subscribeChannel(channelId: String) = perform {
        requireRepository().subscribeChannel(channelId)
        mutableState.value = mutableState.value.copy(
            channels = requireRepository().channels(),
            discoveredChannels = mutableState.value.discoveredChannels.map { channel ->
                if (channel.id == channelId) channel.copy(isSubscribed = true) else channel
            },
            notice = "Channel subscription added.",
        )
    }

    fun startChannelCreation() {
        mutableState.value = mutableState.value.copy(selectedMembers = emptyList(), notice = null, error = null)
    }

    fun createChannel(name: String, description: String, isPublic: Boolean) = perform {
        val selected = mutableState.value.selectedMembers.map { it.id }.distinct()
        require(isPublic || selected.isNotEmpty()) {
            "Choose at least one member when creating a private channel."
        }
        val channel = requireRepository().createChannel(name, description, isPublic, selected)
        mutableState.value = mutableState.value.copy(
            channels = requireRepository().channels(),
            selectedMembers = emptyList(),
            notice = "Channel created.",
            error = null,
        )
    }

    fun trustGroupMember(userId: String) = perform {
        val trusted = requireRepository().trustContact(userId)
        val fingerprint = trusted.publicKey?.let {
            com.nuvora.app.data.NativeCrypto(state.value.session?.id ?: "").fingerprint(it)
        }
        mutableState.value = mutableState.value.copy(
            groupParticipants = mutableState.value.groupParticipants.map { member ->
                if (member.id == userId) {
                    member.copy(
                        publicKey = trusted.publicKey,
                        encryptionFingerprint = fingerprint,
                        verified = fingerprint != null &&
                            trusted.trustedPublicKeyFingerprint == fingerprint,
                    )
                } else {
                    member
                }
            },
            notice = "Group member safety code pinned on this device.",
            error = null,
        )
        syncOnce()
    }

    fun trustContact(userId: String) = perform {
        val trusted = requireRepository().trustContact(userId)
        val fingerprint = trusted.publicKey?.let {
            com.nuvora.app.data.NativeCrypto(state.value.session?.id ?: "").fingerprint(it)
        }
        val currentContact = mutableState.value.contact
        mutableState.value = mutableState.value.copy(
            contact = currentContact?.copy(encryptionFingerprint = fingerprint),
            contactKeyVerified = fingerprint != null &&
                trusted.trustedPublicKeyFingerprint == fingerprint,
            notice = "Safety code verified and pinned on this device.",
            error = null,
        )
        syncOnce()
    }

    fun loadGroups() = perform {
        mutableState.value = mutableState.value.copy(groups = requireRepository().groups())
    }

    fun searchGroups(query: String) = perform {
        if (query.trim().length < 2) {
            mutableState.value = mutableState.value.copy(discoveredGroups = emptyList())
        } else {
            mutableState.value = mutableState.value.copy(
                discoveredGroups = requireRepository().searchGroups(query.trim()),
            )
        }
    }

    fun joinGroup(groupId: String) = perform {
        requireRepository().joinGroup(groupId)
        mutableState.value = mutableState.value.copy(
            groups = requireRepository().groups(),
            notice = "You joined the group.",
        )
    }

    fun setGroupPhoto(base64: String?, mediaType: String?) {
        mutableState.value = mutableState.value.copy(groupPhotoBase64 = base64, groupPhotoType = mediaType)
    }

    fun reportError(error: Throwable) {
        mutableState.value = mutableState.value.copy(error = readableError(error))
    }

    fun addGroupMember(username: String) = perform {
        val user = requireRepository().searchUser(username)
        require(user.encryptionFingerprint != null) {
            "@${user.username} must sign in to NUVORA Android and register an encryption key before joining this encrypted conversation."
        }
        val existing = mutableState.value.selectedMembers
        if (existing.none { it.id == user.id }) {
            mutableState.value = mutableState.value.copy(selectedMembers = existing + user)
        }
    }

    fun removeGroupMember(userId: String) {
        mutableState.value = mutableState.value.copy(
            selectedMembers = mutableState.value.selectedMembers.filterNot { it.id == userId },
        )
    }

    fun createGroup(name: String) = perform {
        val current = mutableState.value
        val photo = current.groupPhotoBase64 ?: error("Choose a group photo before creating the group.")
        val photoType = current.groupPhotoType ?: error("The selected group image type is not supported.")
        require(current.selectedMembers.isNotEmpty()) { "Add at least one other member." }
        requireRepository().createGroup(
            name = name.trim(),
            photoType = photoType,
            photoBase64 = photo,
            memberIds = current.selectedMembers.map { it.id },
        )
        mutableState.value = current.copy(
            groups = requireRepository().groups(),
            groupPhotoBase64 = null,
            groupPhotoType = null,
            selectedMembers = emptyList(),
            notice = "Group created.",
        )
    }

    fun loadNotifications() = perform {
        mutableState.value = mutableState.value.copy(notifications = requireRepository().notifications())
    }

    fun loadPrivacy() = perform {
        mutableState.value = mutableState.value.copy(
            privacyVisible = requireRepository().privacySettings().showLastSeen,
        )
    }

    fun uploadProfilePhoto(mediaType: String, base64: String) = perform {
        val profile = requireRepository().updateProfilePhoto(mediaType, base64)
        mutableState.value = mutableState.value.copy(profile = profile, notice = "Profile photo updated.")
    }

    fun setPrivacy(value: Boolean) = perform {
        val saved = requireRepository().updatePrivacy(value)
        mutableState.value = mutableState.value.copy(
            privacyVisible = saved.showLastSeen,
            notice = if (value) "Last-seen visibility is enabled." else "Last-seen and online status are hidden.",
        )
    }

    fun clearNotice() {
        mutableState.value = mutableState.value.copy(notice = null)
    }

    fun showError(message: String) {
        mutableState.value = mutableState.value.copy(error = message)
    }

    fun logout() = viewModelScope.launch {
        val token = mutableState.value.session?.token
        syncJob?.cancel()
        messageObserver?.cancel()
        WorkManager.getInstance(context).cancelUniqueWork("nuvora-background-sync")
        runCatching { com.google.firebase.messaging.FirebaseMessaging.getInstance().deleteToken() }
        val result = runCatching { auth.logout(token) }
        repository = null
        activeConversation = null
        mutableState.value = AppState(
            loading = false,
            connection = "Signed out",
            error = result.exceptionOrNull()?.let {
                "Signed out on this device; the server could not be reached to revoke the session."
            },
        )
    }

    private fun authenticate(request: suspend () -> Account) = viewModelScope.launch {
        mutableState.value = mutableState.value.copy(busy = true, error = null, notice = null)
        try {
            val account = request()
            val session = auth.restoreSession()
                ?: error("The server signed in, but the local session could not be saved.")
            if (session.id != account.id) error("The saved account did not match the server response.")
            activateSession(session, showLoading = false)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            mutableState.value = mutableState.value.copy(
                loading = false,
                busy = false,
                error = readableError(error),
            )
        }
    }

    private suspend fun activateSession(session: StoredSession, showLoading: Boolean) {
        val api = auth.api()
        val native = NativeRepository(context, session, api)
        repository = native
        val localConversations = native.cachedConversations()
        val localContacts = native.cachedContacts()
        mutableState.value = mutableState.value.copy(
            loading = showLoading,
            busy = false,
            session = session,
            conversations = localConversations,
            contacts = localContacts,
            connection = "Connecting",
            error = null,
        )
        var keyReady = false
        var setupError: String? = null
        try {
            native.registerEncryptionKey()
            keyReady = true
        } catch (error: Exception) {
            setupError = readableError(error)
        }
        try {
            val profile = native.profile()
            val privacyVisible = try {
                native.privacySettings().showLastSeen
            } catch (error: Exception) {
                setupError = setupError ?: readableError(error)
                mutableState.value = mutableState.value.copy(error = setupError)
                mutableState.value.privacyVisible
            }
            mutableState.value = mutableState.value.copy(
                loading = false,
                profile = profile,
                encryptionReady = keyReady,
                privacyVisible = privacyVisible,
                connection = "Connected",
                error = setupError,
            )
            scheduleBackgroundSync()
            syncOnce()
            startSyncLoop()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            mutableState.value = mutableState.value.copy(
                loading = false,
                encryptionReady = keyReady,
                connection = "Offline",
                error = setupError ?: readableError(error),
            )
            scheduleBackgroundSync()
            startSyncLoop()
        }
    }

    private fun startSyncLoop() {
        syncJob?.cancel()
        syncJob = viewModelScope.launch {
            var lastPresence = 0L
            var lastConversations = 0L
            while (mutableState.value.session != null) {
                val now = System.currentTimeMillis()
                try {
                    val repo = requireRepository()
                    if (!mutableState.value.encryptionReady) {
                        repo.registerEncryptionKey()
                        mutableState.value = mutableState.value.copy(encryptionReady = true)
                    }
                    if (now - lastPresence >= 25_000L) {
                        repo.heartbeat()
                        lastPresence = now
                    }
                    val arrived = repo.syncInbox()
                    if (repo.unreadCounts().keys.any { !ChatTools.muted(context, it) }) Notify.newMessages(context, arrived)
                    ChatTools.sweep(context, mutableState.value.session?.id.orEmpty())
                    repo.syncReceipts()
                    repo.retryOutbox()
                    // The chat list includes photos, so fetch it only when needed.
                    if (arrived > 0 || now - lastConversations >= 120_000L) {
                        val conversations = repo.conversations()
                        mutableState.value = mutableState.value.copy(
                            conversations = conversations,
                            connection = "Connected",
                            error = null,
                        )
                        lastConversations = now
                    } else {
                        mutableState.value = mutableState.value.copy(connection = "Connected")
                    }
                    activeConversation?.let { repo.markConversationRead(it) }
                    mutableState.value = mutableState.value.copy(previews = repo.previews(), unread = repo.unreadCounts())
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    if (error is HttpException && error.code() in listOf(401, 403)) {
                        val reason = serverError(error)
                        // A refused action (a block, an admins-only group) must not sign anyone out.
                        if (error.code() == 401 || reason.contains("banned", true)) {
                            expireSession(reason)
                            return@launch
                        }
                    }
                    mutableState.value = mutableState.value.copy(
                        connection = if (error is SecurityException) "Connected" else "Offline",
                        error = readableError(error),
                    )
                }
                delay(1_500L)
            }
        }
    }

    private suspend fun syncOnce() {
        val repo = repository ?: return
        try {
            repo.heartbeat()
            repo.syncInbox()
            repo.syncReceipts()
            repo.retryOutbox()
            mutableState.value = mutableState.value.copy(connection = "Connected")
        } catch (error: Exception) {
            if (error is HttpException && error.code() in listOf(401, 403)) {
                val reason = serverError(error)
                // A refused action (a block, an admins-only group) must not sign anyone out.
                if (error.code() == 401 || reason.contains("banned", true)) {
                    expireSession(reason)
                    return
                }
            }
            mutableState.value = mutableState.value.copy(
                connection = if (error is SecurityException) "Connected" else "Offline",
                error = readableError(error),
            )
        }
    }

    private fun scheduleBackgroundSync() {
        val request = PeriodicWorkRequestBuilder<NativeSyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "nuvora-background-sync",
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    private suspend fun expireSession(reason: String = "") {
        runCatching { auth.logout(mutableState.value.session?.token) }
        syncJob?.cancel()
        WorkManager.getInstance(context).cancelUniqueWork("nuvora-background-sync")
        repository = null
        mutableState.value = AppState(
            loading = false,
            connection = "Signed out",
            error = if (reason.contains("banned", true)) "Your account has been banned." else "You were signed out. This account may have signed in on another phone.",
        )
    }

    private fun perform(action: suspend () -> Unit) = viewModelScope.launch {
        mutableState.value = mutableState.value.copy(busy = true, error = null)
        try {
            action()
            mutableState.value = mutableState.value.copy(busy = false)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            mutableState.value = mutableState.value.copy(busy = false, error = readableError(error))
        }
    }

    private fun requireRepository(): NativeRepository =
        repository ?: error("Sign in to use NUVORA messaging.")

    private fun normalizeInternationalPhone(value: String?): String? {
        val normalized = value.orEmpty().trim().replace(Regex("[()\\s.-]"), "")
        val e164Pattern = Regex("^\\+[1-9]\\d{7,14}$")
        if (e164Pattern.matches(normalized)) return normalized
        val digits = normalized.filter(Char::isDigit)
        if (digits.startsWith("00")) {
            return "+${digits.drop(2)}".takeIf(e164Pattern::matches)
        }
        val accountPhone = mutableState.value.profile?.phoneNumber.orEmpty()
        val countryCode = CallingCodes.firstOrNull { (code, _) -> accountPhone.startsWith(code) }?.first
            ?: return null
        val callingDigits = countryCode.drop(1)
        val internationalDigits = when {
            digits.startsWith(callingDigits) -> digits
            digits.startsWith("0") -> "$callingDigits${digits.drop(1)}"
            countryCode == "+1" && digits.length == 10 -> "$callingDigits$digits"
            else -> "$callingDigits$digits"
        }
        return "+$internationalDigits".takeIf(e164Pattern::matches)
    }

    private fun readableError(error: Throwable): String =
        if (error is HttpException) {
            when (error.code()) {
                400, 401, 403, 404, 409, 429 -> serverError(error)
                else -> serverError(error)
            }
        } else if (error is IOException) {
            "NUVORA could not reach its server. Check your internet connection and try again."
        } else {
            error.message ?: "Could not complete the request."
        }

    private fun serverError(error: HttpException): String {
        val message = runCatching { error.response()?.errorBody()?.string() }.getOrNull()
        val parsed = runCatching {
            JSONObject(message.orEmpty()).optString("error").takeIf { it.isNotBlank() }
        }.getOrNull()
        val reference = runCatching {
            JSONObject(message.orEmpty()).optString("reference").takeIf { it.isNotBlank() }
        }.getOrNull()
        val explanation = parsed ?: "NUVORA server returned ${error.code()}."
        return if (reference != null) "$explanation Reference: $reference" else explanation
    }

    class Factory(private val context: Context) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(AccountViewModel::class.java))
            return AccountViewModel(context) as T
        }
    }
}

@Composable
private fun NuvoraApp(viewModel: AccountViewModel) {
    val state by viewModel.state.collectAsState()
    val nav = rememberNavController()
    val context = LocalContext.current
    UpdateGate()
    state.session?.let { JoinDialog(it.token, viewModel::refresh) }
    state.session?.let { CallHost(it.token); PushRegistration(it.token); BadgeSync(it.token) }
    Prefs.hidePresence = !state.privacyVisible
    Privacy.ownPhoto = state.profile?.photoUrl
    val contactsPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) viewModel.findDeviceContacts()
        else viewModel.reportError(SecurityException("Contacts permission is needed to match your device contacts with NUVORA users."))
    }
    val importContacts: () -> Unit = {
        if (context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            viewModel.findDeviceContacts()
        } else {
            contactsPermission.launch(android.Manifest.permission.READ_CONTACTS)
        }
    }
    LaunchedEffect(state.session?.token) {
        val route = nav.currentDestination?.route
        if (state.session != null && route in setOf("welcome", "login", "register", "recovery")) {
            nav.navigate("home") { popUpTo(nav.graph.id) { inclusive = true } }
        } else if (state.session == null && route != null && route !in setOf("welcome", "login", "register", "recovery")) {
            nav.navigate("welcome") { popUpTo(nav.graph.id) { inclusive = true } }
        }
    }
    if (state.loading) {
        Splash()
        return
    }
    NavHost(navController = nav, startDestination = if (state.session == null) "welcome" else "home") {
        composable("welcome") {
            WelcomeScreen(
                onGetStarted = { nav.navigate("register") },
                onSignIn = { nav.navigate("login") },
            )
        }
        composable("login") {
            LoginScreen(
                state,
                onLogin = viewModel::signIn,
                onUpgrade = viewModel::upgradeLegacyAccount,
                onRegister = { nav.navigate("register") },
                onRecovery = { nav.navigate("recovery") },
            )
        }
        composable("register") {
            RegisterScreen(
                state,
                onRegister = viewModel::register,
                onLogin = { nav.navigate("login") },
            )
        }
        composable("recovery") {
            RecoveryScreen(
                state = state,
                onRequest = viewModel::requestRecovery,
                onReset = viewModel::resetPassword,
                onBack = { nav.popBackStack() },
                onSignedIn = { nav.navigate("home") { popUpTo("welcome") { inclusive = true } } },
            )
        }
        composable("home") {
            HomeHub(
                state = state,
                viewModel = viewModel,
                onOpenChat = { id, nickname ->
                    nav.navigate("chat/$id")
                },
                onOpenGroup = { id -> nav.navigate("group/$id") },
                onOpenChannel = { id -> nav.navigate("channel/$id") },
                onCreateGroup = { nav.navigate("create-group") },
                onCreateChannel = { nav.navigate("create-channel") },
                onProfile = { nav.navigate("profile") },
                onNotifications = { viewModel.loadNotifications(); nav.navigate("notifications") },
                onImportContacts = importContacts,
            )
        }
        composable(
            "chat/{userId}",
            arguments = listOf(navArgument("userId") { type = NavType.StringType }),
        ) { entry ->
            val userId = entry.arguments?.getString("userId").orEmpty()
            LaunchedEffect(userId) { viewModel.openConversation(userId) }
            ConversationScreen(
                state = state,
                onBack = {
                    viewModel.closeConversation()
                    nav.popBackStack()
                },
                onSend = { text -> viewModel.sendMessage(userId, text) },
                onTrust = { viewModel.trustContact(userId) },
                onRefresh = viewModel::refresh,
            )
        }
        composable(
            "group/{groupId}",
            arguments = listOf(navArgument("groupId") { type = NavType.StringType }),
        ) { entry ->
            val groupId = entry.arguments?.getString("groupId").orEmpty()
            LaunchedEffect(groupId) { viewModel.openGroup(groupId) }
            GroupConversationScreen(
                state = state,
                onBack = {
                    viewModel.closeConversation()
                    nav.popBackStack()
                },
                onSend = { text -> viewModel.sendGroupMessage(groupId, text) },
                onTrustMember = viewModel::trustGroupMember,
            )
        }
        composable(
            "channel/{channelId}",
            arguments = listOf(navArgument("channelId") { type = NavType.StringType }),
        ) { entry ->
            val channelId = entry.arguments?.getString("channelId").orEmpty()
            LaunchedEffect(channelId) { viewModel.openChannel(channelId) }
            GroupConversationScreen(
                state = state,
                onBack = {
                    viewModel.closeConversation()
                    nav.popBackStack()
                },
                onSend = { text -> viewModel.sendChannelMessage(channelId, text) },
                onTrustMember = viewModel::trustGroupMember,
            )
        }
        composable("create-group") {
            LaunchedEffect(state.notice) {
                if (state.notice == "Group created.") {
                    viewModel.clearNotice()
                    nav.popBackStack()
                }
            }
            CreateGroupScreen(
                state = state,
                onPhoto = viewModel::setGroupPhoto,
                onPhotoError = viewModel::reportError,
                onAddMember = viewModel::addGroupMember,
                onRemoveMember = viewModel::removeGroupMember,
                onCreate = viewModel::createGroup,
                onBack = { nav.popBackStack() },
            )
        }
        composable("create-channel") {
            LaunchedEffect(state.notice) {
                if (state.notice == "Channel created.") {
                    viewModel.clearNotice()
                    nav.popBackStack()
                }
            }
            CreateChannelScreen(
                state = state,
                onAddMember = viewModel::addGroupMember,
                onRemoveMember = viewModel::removeGroupMember,
                onCreate = viewModel::createChannel,
                onBack = { nav.popBackStack() },
            )
        }
        composable("profile") {
            ProfileScreen(
                state = state,
                onBack = { nav.popBackStack() },
                onSettings = { nav.navigate("settings") },
                onPhoto = viewModel::uploadProfilePhoto,
                onPhotoError = viewModel::reportError,
            )
        }
        composable("settings") {
            SettingsScreen(
                state = state,
                onBack = { nav.popBackStack() },
                onPrivacy = viewModel::setPrivacy,
                onLogout = viewModel::logout,
            )
        }
        composable("notifications") {
            NotificationsScreen(state, onBack = { nav.popBackStack() }, onRefresh = viewModel::loadNotifications)
        }
    }
}

@Composable
private fun SplashScreen(status: String) {
    PageBackground {
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            BrandMark(large = true)
            Spacer(Modifier.height(18.dp))
            Text("Beyond messages.", color = IceWhite, fontSize = 18.sp)
            Text("Beyond distance.", color = ElectricBlue, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(26.dp))
            CircularProgressIndicator(color = ElectricBlue, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
            Spacer(Modifier.height(12.dp))
            Text(status, color = SecondaryText, fontSize = 12.sp)
        }
    }
}

@Composable
private fun WelcomeScreen(onGetStarted: () -> Unit, onSignIn: () -> Unit) {
    PageBackground {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))
            Image(
                androidx.compose.ui.res.painterResource(R.drawable.art_welcome), contentDescription = "NUVORA Premium. Connect Beyond Limits",
                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().weight(6f, fill = false).clip(RoundedCornerShape(28.dp)),
            )
            Spacer(Modifier.weight(1f))
            PrimaryButton("Get Started", false, onGetStarted)
            Spacer(Modifier.height(12.dp))
            SecondaryButton("Sign In", false, onSignIn)
            Spacer(Modifier.height(28.dp))
            Text("Powered by NOOR MODZ", color = SecondaryText, fontSize = 12.sp)
            Spacer(Modifier.height(36.dp))
        }
    }
}

@Composable
private fun LoginScreen(
    state: AppState,
    onLogin: (String, String, String) -> Unit,
    onUpgrade: (String, String, String, String) -> Unit,
    onRegister: () -> Unit,
    onRecovery: () -> Unit,
) {
    var phoneNumber by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var upgrading by remember { mutableStateOf(false) }
    AuthLayout(
        eyebrow = "",
        title = "Welcome Back",
        subtitle = "Sign in to continue.",
        state = state,
    ) {
        NuvoraField(phoneNumber, { phoneNumber = it }, "Phone with country code", leading = "📱", keyboardType = KeyboardType.Phone)
        Text(countryForPhone(phoneNumber), color = SecondaryText, fontSize = 11.sp)
        Spacer(Modifier.height(12.dp))
        NuvoraField(email, { email = it }, "Email", leading = "✉", keyboardType = KeyboardType.Email)
        Spacer(Modifier.height(12.dp))
        if (upgrading) {
            NuvoraField(username, { username = it }, "Existing username")
            Spacer(Modifier.height(12.dp))
            Text(
                "Link an older account using its existing password. If it has no password, use administrator-reviewed recovery.",
                color = SecondaryText,
                fontSize = 11.sp,
                lineHeight = 15.sp,
            )
        }
        NuvoraField(password, { password = it }, if (upgrading) "Existing account password" else "Password", password = true)
        TextButton(
            onClick = onRecovery,
            modifier = Modifier.align(Alignment.End),
        ) { Text("Forgot password?", color = ElectricBlue, fontSize = 13.sp) }
        val complete = phoneNumber.isNotBlank() && email.isNotBlank() && password.isNotBlank() && (!upgrading || username.isNotBlank())
        if (!complete) Text("Enter your phone, email and password to sign in.", color = SecondaryText, fontSize = 12.sp)
        PrimaryButton(if (upgrading) "Link existing account" else "Sign In", state.busy || !complete) {
            if (upgrading) onUpgrade(username, phoneNumber, email, password)
            else onLogin(phoneNumber, email, password)
        }
        TextButton(
            onClick = { upgrading = !upgrading },
            modifier = Modifier.align(Alignment.CenterHorizontally),
        ) {
            Text(
                if (upgrading) "Back to phone and email sign-in" else "Have an older username account? Link it",
                color = SecondaryText,
                fontSize = 12.sp,
            )
        }
        Text("or", color = SecondaryText, modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 6.dp))
        SecondaryButton("Create an Account", false, onRegister)
    }
}

@Composable
private fun RegisterScreen(
    state: AppState,
    onRegister: (String, String, String, String, String, Boolean) -> Unit,
    onLogin: () -> Unit,
) {
    var nickname by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var phoneNumber by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var accepted by remember { mutableStateOf(false) }
    var policy by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    AuthLayout(
        eyebrow = "JOIN NUVORA",
        title = "Create Account",
        subtitle = "Join NUVORA and start chatting",
        state = state,
    ) {
        NuvoraField(username, { username = it }, "Username", leading = "@")
        Spacer(Modifier.height(10.dp))
        NuvoraField(nickname, { nickname = it }, "Display name", leading = "👤")
        Spacer(Modifier.height(10.dp))
        NuvoraField(phoneNumber, { phoneNumber = it }, "Phone with country code", leading = "📱", keyboardType = KeyboardType.Phone)
        Text(countryForPhone(phoneNumber), color = SecondaryText, fontSize = 11.sp)
        Spacer(Modifier.height(10.dp))
        NuvoraField(email, { email = it }, "Email", leading = "✉", keyboardType = KeyboardType.Email)
        Spacer(Modifier.height(10.dp))
        NuvoraField(password, { password = it }, "Password", password = true)
        Text("At least 6 characters, including a symbol such as @ or #.", color = SecondaryText, fontSize = 12.sp)
        Spacer(Modifier.height(10.dp))
        NuvoraField(confirm, { confirm = it }, "Confirm password", password = true)
        if (confirm.isNotEmpty() && confirm != password) Text("Passwords don't match", color = ErrorRed, fontSize = 12.sp)
        Spacer(Modifier.height(14.dp))
        Text(
            "Use at least 6 characters and include at least one special character.",
            color = SecondaryText,
            fontSize = 12.sp,
            lineHeight = 17.sp,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = accepted, onCheckedChange = { accepted = it })
            Column {
                Text("I have read and agree to:", color = SecondaryText, fontSize = 11.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { policy = "Terms of Service" }) { Text("Terms", color = ElectricBlue, fontSize = 11.sp) }
                    TextButton(onClick = { policy = "Privacy Policy" }) { Text("Privacy", color = ElectricBlue, fontSize = 11.sp) }
                    TextButton(onClick = { policy = "Community Guidelines" }) { Text("Guidelines", color = ElectricBlue, fontSize = 11.sp) }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        PrimaryButton("Create account", state.busy || !accepted || confirm != password) {
            onRegister(username, nickname, phoneNumber, email, password, accepted)
        }
        TextButton(
            onClick = {
                val invite = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(
                        Intent.EXTRA_TEXT,
                        "Join me on NUVORA for private messaging. Download the Android app: https://github.com/mayanja2207/Nuvora/releases/download/android-latest/nuvora.apk",
                    )
                }
                context.startActivity(Intent.createChooser(invite, "Invite friends to NUVORA"))
            },
            modifier = Modifier.align(Alignment.CenterHorizontally),
        ) { Text("Invite a friend", color = ElectricBlue) }
        TextButton(onClick = onLogin, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text("Already registered? Sign in", color = SecondaryText)
        }
    }
    policy?.let { title ->
        val policyText = when (title) {
            "Terms of Service" -> "Use NUVORA lawfully and respectfully. You are responsible for your account credentials and activity. Do not abuse, threaten, impersonate, or disrupt other users. NUVORA may restrict accounts that violate these rules. Messaging availability depends on the service and an internet connection."
            "Privacy Policy" -> "NUVORA uses your phone number and email to create and secure your account, and your phone number to match contacts only when you grant Contacts permission and ask to find friends. Contact numbers are sent securely for matching and are not saved by the matching endpoint. Messages are encrypted on your device before upload. Account and service data are processed by the NUVORA server."
            else -> "Be respectful. Do not harass, threaten, impersonate, spam, or share unlawful content. Report abuse through the app. Keep your account credentials private and respect other people’s privacy."
        }
        AlertDialog(
            onDismissRequest = { policy = null },
            title = { Text(title) },
            text = { Text(policyText) },
            confirmButton = { TextButton(onClick = { policy = null }) { Text("Close") } },
        )
    }
}

@Composable
private fun RecoveryScreen(
    state: AppState,
    onRequest: (String, String, String) -> Unit,
    onReset: (String, String, String, String) -> Unit,
    onBack: () -> Unit,
    onSignedIn: () -> Unit,
) {
    var phoneNumber by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    AuthLayout(
        eyebrow = "ACCOUNT RECOVERY",
        title = "Recover access.",
        subtitle = "Recovery requests are reviewed by the platform administrator.",
        state = state,
        onBack = onBack,
    ) {
        NuvoraField(email, { email = it }, "Registered email", keyboardType = KeyboardType.Email)
        Spacer(Modifier.height(10.dp))
        NuvoraField(phoneNumber, { phoneNumber = it }, "Registered phone with country code", keyboardType = KeyboardType.Phone)
        Text(countryForPhone(phoneNumber), color = SecondaryText, fontSize = 11.sp)
        Spacer(Modifier.height(10.dp))
        NuvoraField(username, { username = it }, "Username (older accounts only)")
        Text(
            "Older accounts without phone/email on file need the username so an administrator can verify the request.",
            color = SecondaryText,
            fontSize = 11.sp,
            lineHeight = 15.sp,
        )
        Spacer(Modifier.height(12.dp))
        SecondaryButton("Request recovery", state.busy) { onRequest(phoneNumber, email, username) }
        Spacer(Modifier.height(20.dp))
        HorizontalDivider(color = Color(0xFF27375E))
        Spacer(Modifier.height(18.dp))
        Text("Have an administrator-issued 4-digit code?", color = IceWhite, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(12.dp))
        NuvoraField(code, { code = it.take(4) }, "4-digit code", keyboardType = KeyboardType.Number)
        Spacer(Modifier.height(10.dp))
        NuvoraField(password, { password = it }, "New password", password = true)
        Spacer(Modifier.height(14.dp))
        Text("New password: at least 6 characters, including a symbol such as @ or #.", color = SecondaryText, fontSize = 12.sp)
        PrimaryButton("Reset password", state.busy) { onReset(phoneNumber, email, code, password) }
        if (state.session != null) {
            TextButton(onClick = onSignedIn) { Text("Continue to NUVORA", color = IceWhite) }
        }
    }
}

@Composable
private fun AuthLayout(
    eyebrow: String,
    title: String,
    subtitle: String,
    state: AppState,
    onBack: (() -> Unit)? = null,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    PageBackground {
        Column(
            Modifier.fillMaxSize()
                .padding(horizontal = 22.dp, vertical = 18.dp)
                .padding(WindowInsets.ime.asPaddingValues())
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Top,
        ) {
            if (onBack != null) TextButton(onClick = onBack) { Text("‹  Back", color = SecondaryText) }
            val context = LocalContext.current
            val logo = remember { context.assets.open("app-icon-192.png").use { BitmapFactory.decodeStream(it) }.asImageBitmap() }
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(20.dp))
                Image(logo, contentDescription = "NUVORA", modifier = Modifier.size(120.dp).clip(RoundedCornerShape(28.dp)))
                Text("NUVORA", color = IceWhite, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
                Text("— PREMIUM —", color = Color(0xFFFFC83D), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(16.dp))
                Text(title, color = IceWhite, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(subtitle, color = SecondaryText, fontSize = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Spacer(Modifier.height(22.dp))
            }
            content()
            Feedback(state)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun HomeHub(
    state: AppState,
    viewModel: AccountViewModel,
    onOpenChat: (String, String) -> Unit,
    onOpenGroup: (String) -> Unit,
    onOpenChannel: (String) -> Unit,
    onCreateGroup: () -> Unit,
    onCreateChannel: () -> Unit,
    onProfile: () -> Unit,
    onNotifications: () -> Unit,
    onImportContacts: () -> Unit,
) {
    var tab by remember { mutableStateOf("Chats") }
    LaunchedEffect(tab) {
        when (tab) {
            "Groups" -> viewModel.loadGroups()
            "Channels" -> viewModel.loadChannels()
            "Settings" -> viewModel.loadPrivacy()
        }
    }
    var query by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = tab != "Chats") { tab = "Chats" }
    val context = LocalContext.current
    val logo = remember { context.assets.open("app-icon-192.png").use { BitmapFactory.decodeStream(it) }.asImageBitmap() }
    val chatArea = tab in listOf("Chats", "Groups", "Channels")
    PageBackground {
        Column(Modifier.fillMaxSize().padding(WindowInsets.navigationBars.asPaddingValues())) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box {
                    HeaderIcon(R.drawable.ic_menu, "Menu") { menu = true }
                    androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        listOf<Pair<String, () -> Unit>>(
                            "New group" to onCreateGroup,
                            "New channel" to { viewModel.startChannelCreation(); onCreateChannel() },
                            "Read all" to { viewModel.readAll() },
                            "Invite a friend" to {
                                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, inviteText())
                                context.startActivity(Intent.createChooser(send, "Invite a friend"))
                            },
                            "Contacts" to { tab = "Contacts" },
                            "Settings" to { tab = "Settings" },
                        ).forEach { (label, action) ->
                            androidx.compose.material3.DropdownMenuItem(text = { Text(label) }, onClick = { menu = false; action() })
                        }
                        androidx.compose.material3.DropdownMenuItem(text = { Text("Notifications") }, onClick = { menu = false; onNotifications() })
                        androidx.compose.material3.DropdownMenuItem(text = { Text("Refresh") }, onClick = { menu = false; viewModel.refresh() })
                    }
                }
                if (chatArea) Brand(Modifier.weight(1f))
                else Row(Modifier.weight(1f).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Image(androidx.compose.ui.res.painterResource(R.drawable.nuvora_logo), contentDescription = null, modifier = Modifier.size(38.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (tab == "Status") "Updates" else tab, color = IceWhite, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
                HeaderIcon(R.drawable.ic_search, "Search") { tab = "Chats"; searchOpen = !searchOpen; query = "" }
                HeaderIcon(R.drawable.ic_plus, "New") {
                    when (tab) {
                        "Groups" -> onCreateGroup()
                        "Channels" -> { viewModel.startChannelCreation(); onCreateChannel() }
                        else -> tab = "Contacts"
                    }
                }
            }
            if (state.connection != "Connected") ConnectionBanner(state.connection, state.encryptionReady)
            if (tab == "Chats" && searchOpen) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    placeholder = { Text("⌕  Search chats and people", color = SecondaryText) },
                    shape = RoundedCornerShape(28.dp), colors = fieldColors(),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                )
            }
            if (chatArea) TopTabs(tab) { tab = it }
            if (tab == "Chats") {
                DataBudgetWarning()
                AssistantRow(state.session?.token.orEmpty())
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (tab) {
                    "Chats" -> if (query.isNotBlank()) Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        state.conversations.filter { it.nickname.contains(query.trim(), true) || state.previews[it.id]?.contains(query.trim(), true) == true }
                            .forEach { chat -> ChatRow(chat, state.previews[chat.id], state.unread[chat.id] ?: 0) { onOpenChat(chat.id, chat.nickname) } }
                        PeopleResults(state.session?.token.orEmpty(), query, onOpenChat)
                    } else ChatsPage(state, query, onOpenChat, onContacts = { tab = "Contacts" })
                    "Calls" -> CallLogPage(onOpenChat)
                    "Status" -> StatusPage(
                        state.session?.token.orEmpty(),
                        (state.contacts.map { it.id to it.nickname } + state.conversations.map { it.id to it.nickname }).distinctBy { it.first },
                    ) { userId, userName, text -> Drafts[userId] = text; onOpenChat(userId, userName) }
                    "Communities" -> CommunitiesPage(
                        state.session?.token.orEmpty(),
                        state.groups.map { it.id to it.name },
                        state.channels.map { it.id to it.name },
                        viewModel::refresh,
                    )
                    "Contacts" -> ContactsPage(
                        state = state,
                        onSearch = viewModel::loadContact,
                        onOpen = { user -> onOpenChat(user.id, user.nickname) },
                        onImport = onImportContacts,
                    )
                    "Groups" -> GroupsPage(state, viewModel, onCreateGroup, onOpenGroup)
                    "Channels" -> ChannelsPage(
                        state = state,
                        viewModel = viewModel,
                        onCreate = { viewModel.startChannelCreation(); onCreateChannel() },
                        onOpenChannel = onOpenChannel,
                    )
                    else -> SettingsPage(
                        state = state,
                        onPrivacy = viewModel::setPrivacy,
                        onLogout = viewModel::logout,
                        onProfile = onProfile,
                        onNotifications = onNotifications,
                    )
                }
            }
            BottomNavigation(selected = tab, unread = state.unread.values.sum() + Assistant.unread, name = state.profile?.nickname ?: "?", photo = state.profile?.photoUrl, onSelect = { tab = it })
        }
    }
}

@Composable
private fun ChatsPage(state: AppState, query: String, onOpenChat: (String, String) -> Unit, onContacts: () -> Unit) {
    val context = LocalContext.current
    val chats = state.conversations.filter { it.nickname.contains(query.trim(), ignoreCase = true) }
        .sortedByDescending { it.id in Prefs.pinned }
    var showArchived by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (state.conversations.isEmpty()) {
                EmptyState(
                    icon = "✦",
                    title = "Your conversations start here",
                    subtitle = "Find someone by username to begin an encrypted conversation.",
                    action = "Find people",
                    onAction = onContacts,
                )
            } else {
                LazyColumn(Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 80.dp)) {
                    val hidden = state.conversations.count { it.id in Prefs.archived }
                    if (hidden > 0) item {
                        TextButton(onClick = { showArchived = !showArchived }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (showArchived) "‹ Back to chats" else "🗄 Archived ($hidden)", color = SecondaryText)
                        }
                    }
                    items(chats.filter { (it.id in Prefs.archived) == (showArchived && hidden > 0) }, key = { it.id }) { chat -> ChatRow(chat, state.previews[chat.id], state.unread[chat.id] ?: 0) { onOpenChat(chat.id, chat.nickname) } }
                }
            }
            Feedback(state)
        }
        Box(
            Modifier.align(Alignment.BottomEnd).padding(18.dp).size(58.dp).clip(CircleShape)
                .background(NeonBrush).clickable(onClick = onContacts),
            contentAlignment = Alignment.Center,
        ) { androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_pencil), contentDescription = "New chat", tint = Color.White) }
    }
}

private fun chatTime(timestamp: String?): String = runCatching {
    val input = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US)
    input.timeZone = java.util.TimeZone.getTimeZone("UTC")
    val date = input.parse(timestamp!!.take(19))!!
    val pattern = if (android.text.format.DateUtils.isToday(date.time)) "HH:mm" else "d MMM"
    java.text.SimpleDateFormat(pattern, java.util.Locale.getDefault()).format(date)
}.getOrDefault("")

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ChatRow(chat: Conversation, preview: String?, unread: Int, onClick: () -> Unit) {
    val context = LocalContext.current
    var options by remember { mutableStateOf(false) }
    if (options) AlertDialog(
        onDismissRequest = { options = false },
        title = { Text(chat.nickname) },
        text = {
            Column {
                TextButton(onClick = { Prefs.togglePin(context, chat.id); options = false }) { Text(if (chat.id in Prefs.pinned) "Unpin" else "Pin") }
                TextButton(onClick = { Prefs.toggleArchive(context, chat.id); options = false }) { Text(if (chat.id in Prefs.archived) "Unarchive" else "Archive") }
            }
        },
        confirmButton = { TextButton(onClick = { options = false }) { Text("Close") } },
    )
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 3.dp).background(Color(0xCC10163A), RoundedCornerShape(18.dp)).combinedClickable(onClick = onClick, onLongClick = { options = true }).padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PhotoAvatar(chat.nickname, chat.photoUrl, 58.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text((if (chat.id in Prefs.pinned) "📌 " else "") + chat.nickname, color = IceWhite, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                    TierBadge(chat.id)
                }
                Text(chatTime(chat.lastMessageAt), color = if (unread > 0) Cyan else SecondaryText, fontSize = 12.sp, fontWeight = if (unread > 0) FontWeight.Bold else FontWeight.Normal)
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(preview?.let(::fileLabel) ?: "🔒 Encrypted conversation", color = if (unread > 0) IceWhite else SecondaryText, fontSize = 14.sp, maxLines = 1,
                    fontWeight = if (unread > 0) FontWeight.SemiBold else FontWeight.Normal,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                UnreadBadge(unread, Modifier.padding(start = 8.dp))
            }
        }
    }
}

@Composable
private fun ContactsPage(
    state: AppState,
    onSearch: (String) -> Unit,
    onOpen: (UserProfile) -> Unit,
    onImport: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        NuvoraField(query, { query = it }, "Search by name or username", leading = "⌕")
        PeopleResults(state.session?.token.orEmpty(), query) { id, name -> onOpen(UserProfile(id = id, username = "", nickname = name)) }
        Spacer(Modifier.height(10.dp))
        InviteContacts()
        SecondaryButton("Match device contacts", state.busy, onImport)
        Text(
            "With your permission, up to 250 contact numbers are sent securely to find NUVORA users. Local numbers use your account's country code when available; numbers are not saved to NUVORA.",
            color = SecondaryText,
            fontSize = 11.sp,
            lineHeight = 15.sp,
        )
        state.contact?.let { user ->
            Spacer(Modifier.height(18.dp))
            GlassCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(user.nickname, large = true)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(user.nickname, color = IceWhite, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                        Text("@${user.username}", color = SecondaryText, fontSize = 13.sp)
                        PresenceLabel(user.online, user.lastSeenAt)
                    }
                }
                Spacer(Modifier.height(16.dp))
                PrimaryButton("Message securely", false) { onOpen(user) }
            }
        }
        if (state.matchedContacts.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            Text("On NUVORA", color = IceWhite, fontWeight = FontWeight.SemiBold)
            LazyColumn(Modifier.weight(1f)) {
                items(state.matchedContacts.distinctBy { it.id }, key = { it.id }) { user ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpen(user) }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PhotoAvatar(user.nickname, user.photoUrl, 48.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(user.nickname, color = IceWhite)
                            Text("@${user.username}", color = SecondaryText, fontSize = 11.sp)
                        }
                        Text("Message ›", color = ElectricBlue, fontSize = 12.sp)
                    }
                }
            }
        }
        if (state.contacts.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            Text("Saved contacts", color = IceWhite, fontWeight = FontWeight.SemiBold)
            LazyColumn(Modifier.weight(1f)) {
                items(state.contacts.distinctBy { it.id }, key = { it.id }) { user ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpen(user) }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PhotoAvatar(user.nickname, user.photoUrl, 48.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(user.nickname, color = IceWhite)
                            Text("@${user.username}", color = SecondaryText, fontSize = 11.sp)
                        }
                        PresenceLabel(user.online, user.lastSeenAt, compact = true)
                    }
                }
            }
        }
        Feedback(state)
    }
}

@Composable
private fun GroupsPage(
    state: AppState,
    viewModel: AccountViewModel,
    onCreate: () -> Unit,
    onOpenGroup: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Banner("Create a group", "Bring people together", "Create", onCreate)
        Spacer(Modifier.height(10.dp))
        NuvoraField(query, { query = it }, "Discover groups", leading = "⌕")
        Spacer(Modifier.height(8.dp))
        SecondaryButton("Search groups", state.busy) { viewModel.searchGroups(query) }
        LazyColumn(Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 10.dp)) {
            if (query.isBlank()) {
                items(state.groups, key = { it.id }) { group ->
                    Box {
                        GroupRow(group.name, group.memberCount, true, photoUrl = group.photoUrl) {
                            onOpenGroup(group.id)
                        }
                        UnreadBadge(state.unread[group.id] ?: 0, Modifier.align(Alignment.TopEnd).padding(6.dp))
                    }
                }
            } else {
                items(state.discoveredGroups, key = { it.id }) { group ->
                    GroupRow(group.name, group.memberCount, group.isMember, photoUrl = group.photoUrl) {
                        if (group.isMember) onOpenGroup(group.id) else viewModel.joinGroup(group.id)
                    }
                }
            }
        }
        if (state.groups.isEmpty() && state.discoveredGroups.isEmpty()) {
            Text("Create a group or search for a community.", color = SecondaryText, fontSize = 13.sp)
        }
        Feedback(state)
    }
}

@Composable
private fun ChannelsPage(
    state: AppState,
    viewModel: AccountViewModel,
    onCreate: () -> Unit,
    onOpenChannel: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Banner("Explore channels", "Get the latest updates", "New channel", onCreate)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            NuvoraField(query, { query = it }, "Discover public channels", leading = "⌕", modifier = Modifier.weight(1f))
            TextButton(onClick = { viewModel.searchChannels(query) }) { Text("Search", color = ElectricBlue) }
        }
        Text("Your channels", color = IceWhite, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
        if (state.channels.isEmpty()) {
            Text("Create a channel, subscribe to a public channel, or accept a private invitation.", color = SecondaryText, fontSize = 12.sp)
        }
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 6.dp),
        ) {
            items(state.channels, key = { it.id }) { channel ->
                ChannelRow(
                    name = channel.name,
                    description = channel.description,
                    subscribers = channel.subscriberCount,
                    isPrivate = !channel.isPublic,
                    role = channel.role,
                    action = "Open",
                ) { onOpenChannel(channel.id) }
            }
            if (state.discoveredChannels.isNotEmpty()) {
                item {
                    Text("Discover", color = IceWhite, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(vertical = 8.dp))
                }
            }
            items(state.discoveredChannels, key = { "discover-${it.id}" }) { channel ->
                ChannelRow(
                    name = channel.name,
                    description = channel.description,
                    subscribers = channel.subscriberCount,
                    isPrivate = false,
                    role = null,
                    action = if (channel.isSubscribed) "Open" else "Subscribe",
                ) {
                    if (channel.isSubscribed) onOpenChannel(channel.id)
                    else viewModel.subscribeChannel(channel.id)
                }
            }
        }
        Feedback(state)
    }
}

@Composable
private fun ChannelRow(
    name: String,
    description: String,
    subscribers: Int,
    isPrivate: Boolean,
    role: String?,
    action: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(name, size = 46.dp)
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(name, color = IceWhite, fontWeight = FontWeight.SemiBold)
            Text(
                description.ifBlank { if (isPrivate) "Private channel" else "Public channel" },
                color = SecondaryText,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text("$subscribers subscribers${role?.let { " · $it" }.orEmpty()}", color = SecondaryText, fontSize = 10.sp)
        }
        Text(action, color = if (action == "Open") OnlineGreen else ElectricBlue, fontSize = 12.sp)
    }
}

@Composable
private fun CreateChannelScreen(
    state: AppState,
    onAddMember: (String) -> Unit,
    onRemoveMember: (String) -> Unit,
    onCreate: (String, String, Boolean) -> Unit,
    onBack: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var isPublic by remember { mutableStateOf(true) }
    PageBackground {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 12.dp),
        ) {
            BackHeader("Create channel", onBack)
            Spacer(Modifier.height(12.dp))
            GlassCard {
                NuvoraField(name, { if (it.length <= 48) name = it }, "Channel name")
                Spacer(Modifier.height(10.dp))
                NuvoraField(
                    description,
                    { if (it.length <= 500) description = it },
                    "Description",
                    singleLine = false,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Public channel", color = IceWhite, fontWeight = FontWeight.SemiBold)
                        Text(
                            if (isPublic) "Anyone can discover and subscribe."
                            else "Only invited members can access this channel.",
                            color = SecondaryText,
                            fontSize = 11.sp,
                        )
                    }
                    Switch(checked = isPublic, onCheckedChange = { isPublic = it })
                }
                if (!isPublic) {
                    Text("Invite members", color = IceWhite, fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        NuvoraField(
                            username,
                            { username = it },
                            "Member username",
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { onAddMember(username); username = "" },
                            enabled = !state.busy && username.isNotBlank(),
                        ) { Text("Add", color = ElectricBlue) }
                    }
                    state.selectedMembers.forEach { member ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("@${member.username}", color = IceWhite, modifier = Modifier.weight(1f))
                            TextButton(onClick = { onRemoveMember(member.id) }) {
                                Text("Remove", color = ErrorRed)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                PrimaryButton("Create channel", state.busy || name.trim().length < 2) {
                    onCreate(name, description, isPublic)
                }
            }
            Feedback(state)
        }
    }
}

@Composable
private fun CreateGroupScreen(
    state: AppState,
    onPhoto: (String?, String?) -> Unit,
    onPhotoError: (Throwable) -> Unit,
    onAddMember: (String) -> Unit,
    onRemoveMember: (String) -> Unit,
    onCreate: (String) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            runCatching { readImage(context, uri) }
                .onSuccess { (type, image) -> onPhoto(image, type) }
                .onFailure(onPhotoError)
        }
    }
    PageBackground {
        Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 12.dp)) {
            BackHeader("New group", onBack)
            Spacer(Modifier.height(12.dp))
            GlassCard {
                Text("Group photo", color = IceWhite, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PhotoAvatar(
                        "G",
                        state.groupPhotoBase64?.let { "data:${state.groupPhotoType};base64,$it" },
                        54.dp,
                    )
                    Spacer(Modifier.width(12.dp))
                    SecondaryButton(
                        if (state.groupPhotoBase64 == null) "Choose a photo" else "Change photo",
                        false,
                    ) { imagePicker.launch("image/*") }
                }
                Spacer(Modifier.height(14.dp))
                NuvoraField(name, { name = it }, "Group name")
                Spacer(Modifier.height(14.dp))
                Text("Add members", color = IceWhite, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                NuvoraField(username, { username = it }, "Member username")
                Spacer(Modifier.height(8.dp))
                SecondaryButton("Add member", state.busy) { onAddMember(username); username = "" }
                state.selectedMembers.forEach { member ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("@${member.username}", color = IceWhite, modifier = Modifier.weight(1f))
                        TextButton(onClick = { onRemoveMember(member.id) }) { Text("Remove", color = ErrorRed) }
                    }
                }
                Spacer(Modifier.height(16.dp))
                PrimaryButton("Create group", state.busy) { onCreate(name) }
            }
            Feedback(state)
            Spacer(Modifier.weight(1f))
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ConversationScreen(
    state: AppState,
    onBack: () -> Unit,
    onSend: (String) -> Unit,
    onTrust: () -> Unit,
    onRefresh: () -> Unit,
) {
    var text by remember(state.contact?.id) { mutableStateOf(Drafts[state.contact?.id.orEmpty()].orEmpty()) }
    var onlyStarred by remember { mutableStateOf(false) }
    var stars by remember { mutableStateOf(emptySet<String>()) }
    var timerMenu by remember { mutableStateOf(false) }
    var chatMenu by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var find by remember { mutableStateOf("") }
    var reporting by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }
    var forwarding by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<LocalMessage?>(null) }
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var replyTo by remember(state.contact?.id) { mutableStateOf<String?>(null) }
    val contact = state.contact
    selected?.let { message ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text("Message") },
            text = {
                Column {
                    if (state.contactKeyVerified) Row {
                        listOf("👍", "❤️", "😂", "😮", "😢", "🙏").forEach { emoji ->
                            Text(emoji, fontSize = 26.sp, modifier = Modifier.clickable {
                                onSend("$REACT_PREFIX${message.id}:$emoji")
                                selected = null
                            }.padding(6.dp))
                        }
                    }
                    TextButton(onClick = { forwarding = message.text; selected = null }) { Text("Forward") }
                    if (message.outgoing && state.contactKeyVerified) {
                        if (!message.text.startsWith(FILE_PREFIX)) TextButton(onClick = { editing = message.id; text = message.text.removeSuffix("  (edited)"); selected = null }) { Text("Edit") }
                        TextButton(onClick = { onSend("nvdel:${message.id}"); selected = null }) { Text("Delete for everyone") }
                    }
                    TextButton(onClick = { replyTo = message.text.substringAfterLast("\n").take(60); selected = null }) { Text("Reply") }
                    TextButton(onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("message", message.text))
                        selected = null
                    }) { Text("Copy") }
                    TextButton(onClick = {
                        ChatTools.toggleStar(context, message.id)
                        stars = ChatTools.starred(context)
                        selected = null
                    }) { Text(if (message.id in stars) "Unstar" else "Star") }
                    TextButton(onClick = {
                        val account = state.session?.id.orEmpty()
                        scope.launch { com.nuvora.app.data.NuvoraDatabase.get(context).nativeDao().deleteMessage(account, message.id) }
                        selected = null
                    }) { Text("Delete for me") }
                }
            },
            confirmButton = { TextButton(onClick = { selected = null }) { Text("Close") } },
        )
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Clear this chat?") },
        text = { Text("Messages are removed from this phone only. This can't be undone.") },
        confirmButton = {
            TextButton(onClick = {
                confirmClear = false
                val account = state.session?.id.orEmpty()
                val id = state.contact?.id.orEmpty()
                scope.launch { com.nuvora.app.data.NuvoraDatabase.get(context).nativeDao().clearConversation(account, id) }
            }) { Text("Clear") }
        },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
    )
    if (reporting) ReportUserDialog(state.session?.token.orEmpty(), state.contact?.id.orEmpty()) { reporting = false }
    forwarding?.let { body ->
        AlertDialog(
            onDismissRequest = { forwarding = null },
            title = { Text("Forward to") },
            text = {
                LazyColumn {
                    items(state.conversations, key = { it.id }) { chat ->
                        TextButton(onClick = {
                            Drafts[chat.id] = body
                            forwarding = null
                            android.widget.Toast.makeText(context, "Open ${chat.nickname} and press send", android.widget.Toast.LENGTH_LONG).show()
                        }) { Text(chat.nickname) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { forwarding = null }) { Text("Cancel") } },
        )
    }
    val peer = state.contact?.id.orEmpty()
    androidx.compose.runtime.LaunchedEffect(peer) { stars = ChatTools.starred(context) }
    fun submit() {
        val outgoing = text
        if (outgoing.isNotBlank() && !state.busy && state.contactKeyVerified) {
            onSend(editing?.let { "nvedit:$it:$outgoing" } ?: replyTo?.let { "↩ $it\n$outgoing" } ?: outgoing)
            editing = null
            replyTo = null
            text = ""
            Drafts.remove(state.contact?.id.orEmpty())
        }
    }
    var isBlocked by remember(peer) { mutableStateOf(false) }
    var askBlock by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(peer) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ChatTools.isBlocked(state.session?.token.orEmpty(), peer) }
            ?.let { isBlocked = it }
    }
    fun block(blocked: Boolean) {
        scope.launch {
            val done = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                ChatTools.block(state.session?.token.orEmpty(), peer, blocked)
            }
            if (done) isBlocked = blocked
            val result = if (!done) "Couldn't update. Check your connection." else if (blocked) "Blocked" else "Unblocked"
            android.widget.Toast.makeText(context, result, android.widget.Toast.LENGTH_LONG).show()
        }
    }
    if (askBlock) BlockDialog(state.contact?.nickname ?: "this person", { askBlock = false }) { reason, report ->
        askBlock = false
        block(true)
        if (report) scope.launch {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ChatTools.report(state.session?.token.orEmpty(), peer, reason) }
        }
    }
    if (timerMenu) AlertDialog(
        onDismissRequest = { timerMenu = false },
        title = { Text("Disappearing messages") },
        text = {
            Column {
                listOf("Off" to 0L, "24 hours" to 86400L, "7 days" to 604800L, "90 days" to 7776000L).forEach { (label, seconds) ->
                    TextButton(onClick = {
                        ChatTools.setTimer(context, peer, seconds)
                        onSend("nvtimer:$seconds")
                        timerMenu = false
                    }) { Text(if (ChatTools.timer(context, peer) == seconds) "● $label" else label) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { timerMenu = false }) { Text("Close") } },
    )
    PageBackground {
        Column(
            Modifier.fillMaxSize().background(Prefs.wallpaper())
                .padding(WindowInsets.navigationBars.asPaddingValues())
                .padding(WindowInsets.ime.asPaddingValues()),
        ) {
            replyTo?.let {
                Text("↩ $it   ✕", color = ElectricBlue, fontSize = 12.sp, modifier = Modifier.clickable { replyTo = null }.padding(horizontal = 18.dp, vertical = 4.dp))
            }
            if (isBlocked) BlockedBar({ confirmClear = true }, { block(false) }) else Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onBack) { Text("‹", color = IceWhite, fontSize = 26.sp) }
                var viewing by remember { mutableStateOf(false) }
                val full = remember(contact?.photoUrl) {
                    runCatching {
                        val bytes = Base64.decode(contact!!.photoUrl!!.substringAfter("base64,"), Base64.DEFAULT)
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size).asImageBitmap()
                    }.getOrNull()
                }
                Box(Modifier.clickable(enabled = full != null) { viewing = true }) {
                    PhotoAvatar(contact?.nickname ?: "?", contact?.photoUrl, 40.dp)
                }
                if (viewing && full != null) PhotoViewer(contact?.nickname.orEmpty(), full) { viewing = false }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(contact?.nickname ?: "Conversation", color = IceWhite, fontWeight = FontWeight.SemiBold)
                    PresenceLabel(contact?.online, contact?.lastSeenAt)
                    TierBadge(contact?.id.orEmpty(), 30)
                }
                HeaderIcon(R.drawable.ic_nav_calls, "Voice call") { contact?.let { CallRequest.video = false; CallRequest.photo = it.photoUrl; CallRequest.target = it.id to it.nickname } }
                HeaderIcon(R.drawable.ic_video, "Video call") { contact?.let { CallRequest.video = true; CallRequest.photo = it.photoUrl; CallRequest.target = it.id to it.nickname } }
                Box {
                    TextButton(onClick = { chatMenu = true }) { Text("⋮", color = IceWhite, fontSize = 22.sp) }
                    androidx.compose.material3.DropdownMenu(expanded = chatMenu, onDismissRequest = { chatMenu = false }) {
                        listOf<Pair<String, () -> Unit>>(
                            "Search" to { searching = true },
                            (if (ChatTools.muted(context, peer)) "Unmute" else "Mute notifications") to { ChatTools.toggleMute(context, peer) },
                            "Disappearing messages" to { timerMenu = true },
                            (if (onlyStarred) "Show all messages" else "Starred messages") to { onlyStarred = !onlyStarred },
                            (if (isBlocked) "Unblock" else "Block") to { if (isBlocked) block(false) else askBlock = true },
                            "Change wallpaper" to { Prefs.nextWallpaper(context) },
                            "Clear chat" to { confirmClear = true },
                            "Report user" to { reporting = true },
                            "Refresh" to onRefresh,
                        ).forEach { (label, action) ->
                            androidx.compose.material3.DropdownMenuItem(text = { Text(label) }, onClick = { chatMenu = false; action() })
                        }
                    }
                }
                if (false) TextButton(onClick = onRefresh) { Text("↻", color = ElectricBlue, fontSize = 21.sp) }
            }
            HorizontalDivider(color = Color(0xFF1D2A4E))
            Text(
                if (state.contactKeyVerified) "🔒 End-to-end encrypted" else "Waiting for this contact to open the latest NUVORA",
                color = SecondaryText, fontSize = 11.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            )
            if (searching) Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(find, { find = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text("Search this chat") }, colors = fieldColors())
                TextButton(onClick = { searching = false; find = "" }) { Text("✕") }
            }
            // Latest reaction from each person wins.
            val reactions = state.messages.filter { it.text.startsWith(REACT_PREFIX) }
                .associateBy { it.text.split(":").getOrElse(1) { "" } to it.senderId }
                .entries.groupBy({ it.key.first }, { it.value.text.substringAfterLast(":") })
            if (state.messages.isEmpty()) {
                Box(Modifier.weight(1f)) { EmptyState(
                    icon = "✦",
                    title = "Say hello",
                    subtitle = "Messages are encrypted on this device. The server only holds an unread encrypted envelope temporarily.",
                ) }
            } else {
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    reverseLayout = false,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    items(state.messages.filter { !isControl(it.text) && fileLabel(it.text).contains(find, ignoreCase = true) && (!onlyStarred || it.id in stars) }, key = { it.id }) { message ->
                        Column {
                        if (message.text.startsWith(FILE_PREFIX)) FileBubble(
                            state.session?.token.orEmpty(), message.text, message.outgoing,
                            if (message.outgoing) state.profile?.nickname.orEmpty() else contact?.nickname.orEmpty(),
                            if (message.outgoing) state.profile?.photoUrl else contact?.photoUrl,
                        )
                        else Box(Modifier.swipeToReply { replyTo = message.text.substringAfterLast("\n").take(60) }.combinedClickable(onClick = {}, onLongClick = { selected = message })) {
                            MessageBubble(message)
                        }
                        if (message.id in stars) Text("⭐", fontSize = 12.sp, modifier = Modifier.align(if (message.outgoing) Alignment.End else Alignment.Start))
                        reactions[message.id]?.let {
                            Text(
                                it.joinToString(" "), fontSize = 16.sp,
                                modifier = Modifier.align(if (message.outgoing) Alignment.End else Alignment.Start),
                            )
                        }
                        }
                    }
                }
            }
            state.notice?.let {
                Text(it, color = SecondaryText, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 15.dp, vertical = 4.dp))
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AttachButton(state.session?.token.orEmpty(), contact?.id.orEmpty(), contact != null && state.contactKeyVerified, onSend)
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= 2000) { text = it; Drafts[state.contact?.id.orEmpty()] = it } },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Type a message…", color = SecondaryText) },
                    shape = RoundedCornerShape(24.dp),
                    colors = fieldColors(),
                    maxLines = 4,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        imeAction = if (ChatTools.enterSends(context)) androidx.compose.ui.text.input.ImeAction.Send else androidx.compose.ui.text.input.ImeAction.Default,
                    ),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = { submit() }),
                )
                if (text.isBlank()) VoiceButton(state.session?.token.orEmpty(), contact?.id.orEmpty(), contact != null && state.contactKeyVerified, onSend)
                if (text.isNotBlank()) Button(
                    onClick = { submit() },
                    enabled = text.isNotBlank() && !state.busy && state.contactKeyVerified,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                    modifier = Modifier.size(48.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                ) { Text("➤", color = IceWhite) }
            }
            Feedback(state)
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun GroupConversationScreen(
    state: AppState,
    onBack: () -> Unit,
    onSend: (String) -> Unit,
    onTrustMember: (String) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var replyTo by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<LocalMessage?>(null) }
    var managing by remember { mutableStateOf(false) }
    var headerMenu by remember { mutableStateOf(false) }
    var calling by remember { mutableStateOf(false) }
    val currentUserId = state.session?.id
    val recipients = state.groupParticipants.filterNot { it.id == currentUserId }
    val channel = state.activeChannel
    val canSend = recipients.isNotEmpty() && recipients.all { it.verified && it.publicKey != null } &&
        (channel == null || channel.role == "owner" || channel.role == "admin")
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val spaceKind = if (state.activeChannel != null) "channel" else "group"
    val spaceId = state.activeChannel?.id ?: state.activeGroup?.id.orEmpty()
    val meta = remember(spaceId) { GroupMeta() }
    androidx.compose.runtime.LaunchedEffect(spaceId, managing) {
        while (spaceId.isNotEmpty()) {
            meta.load(state.session?.token.orEmpty(), spaceKind, spaceId)
            kotlinx.coroutines.delay(30_000)
        }
    }
    fun pin(messageId: String) {
        val body = org.json.JSONObject().put("action", "pin").put("value", messageId)
        scope.launch { meta.load(state.session?.token.orEmpty(), spaceKind, spaceId, body) }
    }
    selected?.let { message ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text("Message") },
            text = {
                Column {
                    TextButton(onClick = { replyTo = fileLabel(message.text).substringAfterLast("\n").take(60); selected = null }) { Text("Reply") }
                    if (meta.manager) TextButton(onClick = { pin(message.id); selected = null }) { Text("Pin message") }
                    if (message.outgoing) {
                        TextButton(onClick = { editing = message.id; text = message.text.removeSuffix("  (edited)"); selected = null }) { Text("Edit") }
                        TextButton(onClick = { onSend("nvdel:${message.id}"); selected = null }) { Text("Delete for everyone") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { selected = null }) { Text("Close") } },
        )
    }
    if (calling) GroupCallDialog(state.session?.token.orEmpty(), state.activeGroup?.id.orEmpty(), state.activeGroup?.name.orEmpty()) { calling = false }
    if (managing) ManageDialog(
        state.session?.token.orEmpty(),
        if (state.activeChannel != null) "channel" else "group",
        state.activeChannel?.id ?: state.activeGroup?.id.orEmpty(),
    ) { managing = false }
    PageBackground {
        Column(
            Modifier.fillMaxSize()
                .padding(WindowInsets.navigationBars.asPaddingValues())
                .padding(WindowInsets.ime.asPaddingValues()),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onBack) { Text("‹", color = IceWhite, fontSize = 26.sp) }
                Box(Modifier.clickable { managing = true }) { PhotoAvatar(state.activeGroup?.name ?: "Group", state.activeGroup?.photoUrl, 40.dp) }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f).clickable { managing = true }) {
                    Text(state.activeGroup?.name ?: "Group conversation", color = IceWhite, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (channel == null) {
                            "${state.activeGroup?.memberCount ?: state.groupParticipants.size} members · encrypted text"
                        } else {
                            "${channel.subscriberCount} subscribers · ${if (channel.isPublic) "public" else "private"} channel"
                        },
                        color = SecondaryText,
                        fontSize = 11.sp,
                    )
                }
                if (state.activeChannel == null && state.activeGroup != null) HeaderIcon(R.drawable.ic_nav_calls, "Group call") {
                    calling = true
                    onSend("📞 I started a group voice call. Tap the call icon to join.")
                }
                Box {
                    TextButton(onClick = { headerMenu = true }) { Text("⚙", color = IceWhite, fontSize = 22.sp) }
                    androidx.compose.material3.DropdownMenu(expanded = headerMenu, onDismissRequest = { headerMenu = false }) {
                        listOf<Pair<String, () -> Unit>>(
                            "Info and members" to { managing = true },
                            (if (ChatTools.muted(context, spaceId)) "Unmute" else "Mute notifications") to { ChatTools.toggleMute(context, spaceId) },
                            "Change wallpaper" to { Prefs.nextWallpaper(context) },
                        ).forEach { (label, action) ->
                            androidx.compose.material3.DropdownMenuItem(text = { Text(label) }, onClick = { headerMenu = false; action() })
                        }
                    }
                }
            }
            val pinnedText = state.messages.find { it.id == meta.pinned }?.let { fileLabel(it.text) }
            if (pinnedText != null) Row(Modifier.fillMaxWidth().background(Color(0xFF17204F)).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("📌 " + pinnedText, color = IceWhite, maxLines = 2, fontSize = 13.sp, modifier = Modifier.weight(1f))
                if (meta.manager) Text("✕", color = SecondaryText, modifier = Modifier.clickable { pin("") }.padding(8.dp))
            }
            HorizontalDivider(color = Color(0xFF1D2A4E))

            if (state.messages.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        if (channel == null) {
                            "Encrypted group messages appear here after members verify one another."
                        } else {
                            "Encrypted channel posts from verified subscribers appear here."
                        },
                        color = SecondaryText,
                        fontSize = 12.sp,
                    )
                }
            } else {
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    items(state.messages.filter { !isControl(it.text) }, key = { it.id }) { message ->
                        Box(Modifier.swipeToReply { replyTo = fileLabel(message.text).substringAfterLast("\n").take(60) }
                            .combinedClickable(onClick = {}, onLongClick = { selected = message })) {
                            if (message.text.startsWith(FILE_PREFIX)) {
                                val sender = state.groupParticipants.find { it.id == message.senderId }
                                FileBubble(
                                    state.session?.token.orEmpty(), message.text, message.outgoing,
                                    if (message.outgoing) state.profile?.nickname.orEmpty() else sender?.nickname.orEmpty(),
                                    if (message.outgoing) state.profile?.photoUrl else sender?.photoUrl,
                                )
                            } else MessageBubble(message.copy(text = fileLabel(message.text)))
                        }
                    }
                }
            }
            state.notice?.let {
                Text(it, color = SecondaryText, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 15.dp, vertical = 4.dp))
            }
            replyTo?.let {
                Text("↩ $it   ✕", color = ElectricBlue, fontSize = 12.sp, modifier = Modifier.clickable { replyTo = null }.padding(horizontal = 18.dp, vertical = 4.dp))
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AttachButton(state.session?.token.orEmpty(), state.activeChannel?.id ?: state.activeGroup?.id.orEmpty(), canSend, onSend)
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= 2000) text = it },
                    modifier = Modifier.weight(1f),
                    placeholder = {
                        Text(
                            when {
                                channel != null && channel.role !in setOf("owner", "admin") -> "Subscribers cannot publish"
                                canSend && channel != null -> "Publish encrypted update…"
                                canSend -> "Message the group…"
                                else -> "Waiting for members to update NUVORA"
                            },
                            color = SecondaryText,
                        )
                    },
                    shape = RoundedCornerShape(24.dp),
                    colors = fieldColors(),
                    maxLines = 4,
                )
                if (text.isBlank()) VoiceButton(state.session?.token.orEmpty(), state.activeChannel?.id ?: state.activeGroup?.id.orEmpty(), canSend, onSend)
                if (text.isNotBlank()) Button(
                    onClick = {
                        val outgoing = text
                        if (outgoing.isNotBlank()) {
                            onSend(editing?.let { "nvedit:$it:$outgoing" } ?: replyTo?.let { "↩ $it\n$outgoing" } ?: outgoing)
                            editing = null
                            replyTo = null
                            text = ""
                        }
                    },
                    enabled = text.isNotBlank() && !state.busy && canSend,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                    modifier = Modifier.size(48.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                ) { Text("➤", color = IceWhite) }
            }
            Feedback(state)
        }
    }
}

@Composable
private fun MessageBubble(message: LocalMessage) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (message.outgoing) Arrangement.End else Arrangement.Start,
    ) {
        Column(
            Modifier.widthIn(max = 300.dp)
                .background(
                    brush = if (message.outgoing) Brush.linearGradient(listOf(Violet, Color(0xFF4A3AF0)))
                    else Brush.linearGradient(listOf(PanelLight, Panel)),
                    shape = RoundedCornerShape(
                        topStart = 17.dp,
                        topEnd = 17.dp,
                        bottomEnd = if (message.outgoing) 5.dp else 17.dp,
                        bottomStart = if (message.outgoing) 17.dp else 5.dp,
                    ),
                )
                .border(1.dp, if (message.outgoing) Color(0x66C084FC) else Color(0x664A5CFF), RoundedCornerShape(17.dp))
                .padding(horizontal = 13.dp, vertical = 10.dp),
        ) {
            LinkedText(message.text, IceWhite, if (Prefs.bigText) 19.sp else 15.sp, if (Prefs.bigText) 25.sp else 20.sp)
            Spacer(Modifier.height(3.dp))
            Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                Text(messageTime(message.createdAt), color = IceWhite.copy(alpha = 0.68f), fontSize = 9.sp)
                if (message.outgoing) {
                    Spacer(Modifier.width(4.dp))
                    val color = when (message.status) {
                        "read" -> Color(0xFF29D3FF)
                        "delivered" -> IceWhite.copy(alpha = 0.75f)
                        else -> IceWhite.copy(alpha = 0.65f)
                    }
                    Text(
                        when (message.status) {
                            "read", "delivered" -> "✓✓"
                            "sent" -> "✓"
                            else -> "◷"
                        },
                        color = color,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun ProfileScreen(
    state: AppState,
    onBack: () -> Unit,
    onSettings: () -> Unit,
    onPhoto: (String, String) -> Unit,
    onPhotoError: (Throwable) -> Unit,
) {
    val context = LocalContext.current
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            runCatching { readImage(context, uri) }
                .onSuccess { (type, image) -> onPhoto(type, image) }
                .onFailure(onPhotoError)
        }
    }
    PageBackground {
        Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 12.dp)) {
            BackHeader("My profile", onBack)
            Spacer(Modifier.height(18.dp))
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.background(NeonBrush, CircleShape).padding(4.dp)) {
                    PhotoAvatar(
                        name = state.profile?.nickname ?: state.session?.nickname.orEmpty(),
                        photoUrl = state.profile?.photoUrl,
                        size = 128.dp,
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(state.profile?.nickname ?: state.session?.nickname.orEmpty(), color = IceWhite, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    TierBadge(state.session?.id.orEmpty(), 28)
                }
                Text("@${state.profile?.username ?: state.session?.username.orEmpty()}", color = SecondaryText)
                Spacer(Modifier.height(8.dp))
                PresenceLabel(state.profile?.online, state.profile?.lastSeenAt)
                Spacer(Modifier.height(16.dp))
                PrimaryButton("Change profile photo", state.busy) { imagePicker.launch("image/*") }
            }
            Spacer(Modifier.height(14.dp))
            GlassCard {
                ProfileFact("Account", state.session?.username ?: "—")
                ProfileFact("Private messages", "Encrypted on device")
                ProfileFact("Delivery", "Temporary encrypted relay")
                ProfileFact("History", "Stored on this device")
            }
            Spacer(Modifier.height(12.dp))
            SecondaryButton("Account settings", false, onSettings)
        }
    }
}

@Composable
private fun SettingsScreen(
    state: AppState,
    onBack: () -> Unit,
    onPrivacy: (Boolean) -> Unit,
    onLogout: () -> Unit,
) {
    PageBackground {
        Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 12.dp)) {
            BackHeader("Settings", onBack)
            Spacer(Modifier.height(15.dp))
            GlassCard {
                Text("Privacy & security", color = IceWhite, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Show online and last seen", color = IceWhite, fontSize = 14.sp)
                        Text("When off, others will not see your presence.", color = SecondaryText, fontSize = 11.sp)
                    }
                    Switch(checked = state.privacyVisible, onCheckedChange = onPrivacy)
                }
                HorizontalDivider(color = Color(0xFF27375E), modifier = Modifier.padding(vertical = 10.dp))
                Text("Encryption", color = IceWhite, fontWeight = FontWeight.SemiBold)
                Text(
                    if (state.encryptionReady) "This device has a registered RSA encryption key."
                    else "Encryption key registration is unavailable while offline.",
                    color = if (state.encryptionReady) OnlineGreen else SecondaryText,
                    fontSize = 12.sp,
                )
            }
            Spacer(Modifier.height(12.dp))
            Text("Messages are cached locally with device-keystore encryption. The server temporarily relays encrypted messages until the recipient stores them.", color = SecondaryText, fontSize = 12.sp, lineHeight = 17.sp)
            Spacer(Modifier.weight(1f))
            SecondaryButton("Sign out", false, onLogout)
            Feedback(state)
        }
    }
}

@Composable
private fun SettingsPage(
    state: AppState,
    onPrivacy: (Boolean) -> Unit,
    onLogout: () -> Unit,
    onProfile: () -> Unit,
    onNotifications: () -> Unit,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.background(NeonBrush, CircleShape).padding(3.dp)) { PhotoAvatar(state.profile?.nickname ?: "?", state.profile?.photoUrl, 96.dp) }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(state.profile?.nickname ?: "", color = IceWhite, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                TierBadge(state.session?.id.orEmpty(), 30)
            }
            Text(listOfNotNull(state.profile?.phoneNumber, state.profile?.username?.let { "@$it" }).joinToString(" • "), color = SecondaryText, fontSize = 13.sp)
        }
        Spacer(Modifier.height(14.dp))
        GlassCard {
            SettingsItem("👤", ElectricBlue, "Account", "Photo and profile", onProfile)
            SettingsItem("🔔", ErrorRed, "Notifications", "Messages and alerts", onNotifications)
        }
        Spacer(Modifier.height(12.dp))
        GlassCard {
            Text("Privacy & security", color = IceWhite, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Show online and last seen", color = IceWhite, modifier = Modifier.weight(1f))
                Switch(checked = state.privacyVisible, onCheckedChange = onPrivacy)
            }
            ReceiptSwitch(state.session?.token.orEmpty())
            PrivacySwitches()
        }
        Spacer(Modifier.height(12.dp))
        var premiumOpen by remember { mutableStateOf(false) }
        GlassCard { SettingsItem("👑", Gold, "NUVORA plans", if (Membership.premium) "Your plan is active  ›" else "ELITE from $" + "5 a month  ›") { premiumOpen = true } }
        if (premiumOpen) PremiumDialog(state.session?.token.orEmpty()) { premiumOpen = false }
        Spacer(Modifier.height(12.dp))
        GlassCard {
            val settingsContext = LocalContext.current
            var enter by remember { mutableStateOf(ChatTools.enterSends(settingsContext)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Enter key sends", color = IceWhite, modifier = Modifier.weight(1f))
                Switch(checked = enter, onCheckedChange = { enter = it; ChatTools.setEnterSends(settingsContext, it) })
            }
        }
        Spacer(Modifier.height(12.dp))
        GlassCard { AccountSecurity(state.session?.token.orEmpty(), onLogout) }
        Spacer(Modifier.height(12.dp))
        GlassCard { DataBudgetSettings() }
        Spacer(Modifier.height(12.dp))
        GlassCard { Prefs.WallpaperPicker() }
        Spacer(Modifier.height(12.dp))
        GlassCard { ReportProblem(state.session?.token.orEmpty()) }
        Spacer(Modifier.height(12.dp))
        SecondaryButton("Sign out", false, onLogout)
        Feedback(state)
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun NotificationsScreen(state: AppState, onBack: () -> Unit, onRefresh: () -> Unit) {
    PageBackground {
        Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 12.dp)) {
            BackHeader("Notifications", onBack, action = "Refresh", onAction = onRefresh)
            if (state.notifications.isEmpty()) {
                EmptyState(icon = "♧", title = "You're all caught up", subtitle = "Notifications from this server will appear here.")
            } else {
                LazyColumn(Modifier.weight(1f)) {
                    items(state.notifications, key = { it.id }) { notification ->
                        GlassCard {
                            Text(notification.body, color = IceWhite, fontSize = 14.sp)
                            Spacer(Modifier.height(4.dp))
                            Text(notification.createdAt, color = SecondaryText, fontSize = 10.sp)
                        }
                    }
                }
            }
            Feedback(state)
        }
    }
}

@Composable
private fun UnsupportedPage(title: String, subtitle: String, icon: String) {
    Column(
        Modifier.fillMaxSize().padding(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(icon, color = ElectricBlue, fontSize = 38.sp)
        Spacer(Modifier.height(12.dp))
        Text(title, color = IceWhite, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(subtitle, color = SecondaryText, fontSize = 13.sp, lineHeight = 18.sp)
    }
}

@Composable
private fun BottomNavigation(selected: String, unread: Int, name: String, photo: String?, onSelect: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().background(Color(0xEE050A2E))) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(NeonBrush))
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            listOf("Chats", "Status", "Communities", "Calls").forEach { label ->
                val active = selected == label
                val icon = when (label) {
                    "Chats" -> R.drawable.ic_nav_chats
                    "Status" -> R.drawable.ic_nav_updates
                    "Calls" -> R.drawable.ic_nav_calls
                    else -> R.drawable.ic_nav_communities
                }
                Column(Modifier.weight(1f).clickable { onSelect(label) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box {
                        Image(
                            androidx.compose.ui.res.painterResource(
                                when (label) {
                                    "Chats" -> R.drawable.art_chats
                                    "Status" -> R.drawable.art_updates
                                    "Calls" -> R.drawable.art_calls
                                    else -> R.drawable.art_communities
                                },
                            ),
                            contentDescription = label, modifier = Modifier.size(if (active) 40.dp else 34.dp),
                            alpha = if (active) 1f else 0.55f,
                        )
                        if (label == "Chats") UnreadBadge(unread, Modifier.align(Alignment.TopEnd))
                    }
                    Text(if (label == "Status") "Updates" else label, color = if (active) Cyan else SecondaryText, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun GroupRow(
    name: String,
    members: Int,
    isMember: Boolean?,
    photoUrl: String? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().neonCard().clickable(enabled = isMember != null) { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PhotoAvatar(name, photoUrl, 48.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, color = IceWhite, fontWeight = FontWeight.SemiBold)
            Text("$members members · group", color = SecondaryText, fontSize = 11.sp)
        }
        if (isMember == false) Text("Join", color = ElectricBlue, fontSize = 12.sp)
        else Text("Joined", color = OnlineGreen, fontSize = 11.sp)
    }
}

@Composable
private fun FeaturePill(icon: String, label: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(icon, color = ElectricBlue, fontSize = 18.sp)
        Spacer(Modifier.width(12.dp))
        Text(label, color = SecondaryText, fontSize = 14.sp)
    }
}

@Composable
private fun Avatar(name: String, large: Boolean = false, size: androidx.compose.ui.unit.Dp = if (large) 72.dp else 48.dp) {
    Box(
        Modifier.size(size).background(
            Brush.linearGradient(listOf(ElectricBlue, ElectricViolet)),
            CircleShape,
        ),
        contentAlignment = Alignment.Center,
    ) {
        Text(name.take(1).uppercase(), color = IceWhite, fontSize = if (large) 27.sp else 18.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun PhotoAvatar(name: String, photoUrl: String?, size: androidx.compose.ui.unit.Dp) {
    val bitmap = remember(photoUrl) {
        runCatching {
            val encoded = photoUrl?.substringAfter("base64,") ?: return@runCatching null
            val bytes = Base64.decode(encoded, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull()
    }
    if (bitmap == null) {
        Avatar(name, size = size)
    } else {
        Image(
            bitmap = bitmap,
            contentDescription = "$name profile photo",
            modifier = Modifier.size(size).clip(CircleShape),
        )
    }
}

@Composable
private fun PresenceLabel(online: Boolean?, lastSeenAt: String?, compact: Boolean = false) {
    if (Prefs.hidePresence && !Membership.premium) return
    val text = when (online) {
        true -> "Online"
        false -> if (lastSeenAt.isNullOrBlank()) "Offline" else "Last seen ${formatPresenceTime(lastSeenAt)}"
        null -> "Last seen hidden"
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (online == true) {
            Box(Modifier.size(6.dp).background(OnlineGreen, CircleShape))
            Spacer(Modifier.width(5.dp))
        }
        Text(
            text,
            color = if (online == true) OnlineGreen else SecondaryText,
            fontSize = if (compact) 9.sp else 11.sp,
        )
    }
}

private fun formatPresenceTime(timestamp: String): String = try {
    java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US)
        .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
        .parse(timestamp)
        ?.let {
            java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(it)
        } ?: "recently"
} catch (_: Exception) {
    "recently"
}

@Composable
private fun ConnectionBanner(status: String, encryptionReady: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val color = if (status == "Connected") OnlineGreen else SecondaryText
        Box(Modifier.size(6.dp).background(color, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(status, color = color, fontSize = 10.sp)
        Spacer(Modifier.weight(1f))
        Text(
            if (encryptionReady) "DEVICE ENCRYPTION ON" else "CONNECTING SECURELY",
            color = ElectricBlue,
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun EmptyState(
    icon: String,
    title: String,
    subtitle: String,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(icon, color = ElectricBlue, fontSize = 34.sp)
        Spacer(Modifier.height(10.dp))
        Text(title, color = IceWhite, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(subtitle, color = SecondaryText, fontSize = 12.sp, lineHeight = 17.sp)
        if (action != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            PrimaryButton(action, false, onAction)
        }
    }
}

@Composable
private fun BackHeader(title: String, onBack: () -> Unit, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onBack) { Text("‹", color = IceWhite, fontSize = 26.sp) }
        Text(title, color = IceWhite, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (action != null && onAction != null) TextButton(onClick = onAction) { Text(action, color = ElectricBlue) }
    }
}

@Composable
private fun ProfileFact(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
        Text(label, color = SecondaryText, modifier = Modifier.weight(1f), fontSize = 13.sp)
        Text(value, color = IceWhite, fontSize = 13.sp)
    }
}

@Composable
private fun SettingRow(title: String, detail: String, icon: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(icon, color = ElectricBlue, fontSize = 17.sp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = IceWhite, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(detail, color = SecondaryText, fontSize = 10.sp)
        }
        Text("›", color = SecondaryText)
    }
}

@Composable
private fun NuvoraField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    password: Boolean = false,
    keyboardType: KeyboardType = if (password) KeyboardType.Password else KeyboardType.Text,
    leading: String? = null,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
) {
    var reveal by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        leadingIcon = leading?.let { { Text(it, color = SecondaryText) } },
        trailingIcon = if (password) { { TextButton(onClick = { reveal = !reveal }) { Text(if (reveal) "Hide" else "Show", color = ElectricBlue, fontSize = 12.sp) } } } else null,
        modifier = modifier.fillMaxWidth(),
        singleLine = singleLine,
        maxLines = if (singleLine) 1 else 5,
        visualTransformation = if (password && !reveal) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        shape = RoundedCornerShape(14.dp),
        colors = fieldColors(),
    )
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = IceWhite,
    unfocusedTextColor = IceWhite,
    focusedBorderColor = ElectricBlue,
    unfocusedBorderColor = Color(0xFF334267),
    focusedLabelColor = ElectricBlue,
    unfocusedLabelColor = SecondaryText,
    cursorColor = ElectricBlue,
    focusedContainerColor = PanelLight.copy(alpha = 0.65f),
    unfocusedContainerColor = PanelLight.copy(alpha = 0.4f),
)

@Composable
private fun PrimaryButton(text: String, busy: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(52.dp).clip(CircleShape)
            .background(Brush.horizontalGradient(listOf(ElectricViolet, ElectricBlue)), alpha = if (busy) 0.45f else 1f)
            .clickable(enabled = !busy, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun SecondaryButton(text: String, busy: Boolean, onClick: () -> Unit) {
    androidx.compose.material3.OutlinedButton(
        onClick = onClick,
        enabled = !busy,
        modifier = Modifier.fillMaxWidth().height(48.dp),
        shape = CircleShape,
        border = androidx.compose.foundation.BorderStroke(1.dp, ElectricViolet),
    ) { Text(text, color = IceWhite, fontWeight = FontWeight.Medium) }
}

@Composable
private fun GlassCard(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .neonCard()
            .padding(17.dp),
        content = content,
    )
}

@Composable
private fun Feedback(state: AppState) {
    state.error?.let {
        Spacer(Modifier.height(8.dp))
        Text(it, color = ErrorRed, fontSize = 12.sp, lineHeight = 17.sp)
    }
    state.notice?.let {
        Spacer(Modifier.height(6.dp))
        Text(it, color = OnlineGreen, fontSize = 11.sp, lineHeight = 15.sp)
    }
}

@Composable
private fun BrandMark(large: Boolean = false) {
    Image(
        androidx.compose.ui.res.painterResource(R.drawable.nuvora_logo), contentDescription = "NUVORA",
        modifier = Modifier.size(if (large) 110.dp else 42.dp),
    )
}

@Composable
private fun PageBackground(content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    Box(Modifier.fillMaxSize().nebula(), content = content)
}

private fun readImage(context: Context, uri: Uri): Pair<String, String> {
    val mediaType = context.contentResolver.getType(uri) ?: "image/png"
    require(mediaType in setOf("image/jpeg", "image/png", "image/webp")) {
        "Choose a JPEG, PNG, or WebP image."
    }
    val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
        val result = input.readBytes()
        require(result.size <= 2 * 1024 * 1024) { "Group photos must be 2 MB or smaller." }
        result
    } ?: error("Could not read the selected image.")
    return mediaType to Base64.encodeToString(bytes, Base64.NO_WRAP)
}

private fun messageTime(timestamp: Long): String =
    java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(timestamp))
