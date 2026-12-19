package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.BuildConfig
import com.example.data.*
import com.example.localization.AppStrings
import com.example.ui.MainViewModel
import com.example.ui.components.EmailVerificationCard
import com.example.ui.components.WeAppAvatar
import com.example.ui.components.WeAppGradientButton
import com.example.ui.components.WeAppOutlinedButton
import com.example.ui.components.WeSecondaryTopBar
import com.example.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun EditProfileScreen(
    currentUser: PrivateUser,
    isSubmitting: Boolean,
    loadingActions: Set<String> = emptySet(),
    strings: AppStrings,
    onSaveAccount: (
        displayName: String,
        username: String,
        email: String,
        phone: String,
        dateOfBirth: String,
        gender: String,
        country: CountryInfo,
        state: String,
        city: String,
        bio: String,
        website: String,
        work: String,
        education: String,
        relationshipStatus: String,
        photoUrl: String,
        coverPhotoUrl: String
    ) -> Unit,
    onEmailVerified: (email: String, verificationProof: String) -> Unit = { _, _ -> },
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var displayName by remember(currentUser.userId) { mutableStateOf(currentUser.displayName) }
    var username by remember(currentUser.userId) { mutableStateOf(currentUser.username) }
    var email by remember(currentUser.userId) { mutableStateOf(currentUser.email) }
    var verifiedEmailAddress by remember(currentUser.userId) {
        mutableStateOf(
            if (currentUser.emailVerified && currentUser.email.isNotBlank()) {
                currentUser.email.trim().lowercase()
            } else null
        )
    }
    val preservedCountry = remember(currentUser.countryCode) { GlobalCountries.byCode(currentUser.countryCode) }
    val preservedState = remember(currentUser.countryCode, currentUser.state) {
        currentUser.state.ifBlank { preservedCountry.defaultState }
    }
    var bio by remember(currentUser.userId) { mutableStateOf(currentUser.bio) }
    var work by remember(currentUser.userId) { mutableStateOf(currentUser.work) }
    var education by remember(currentUser.userId) { mutableStateOf(currentUser.education) }
    var city by remember(currentUser.userId) { mutableStateOf(currentUser.city) }
    var website by remember(currentUser.userId) { mutableStateOf(currentUser.website) }
    var relationshipStatus by remember(currentUser.userId) { mutableStateOf(currentUser.relationshipStatus) }
    var photoUrl by remember(currentUser.userId) { mutableStateOf(currentUser.photoUrl) }
    var coverPhotoUrl by remember(currentUser.userId) { mutableStateOf(currentUser.coverPhotoUrl) }

    var uploadingMedia by remember { mutableStateOf(false) }

    val profilePhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            uploadingMedia = true
            scope.launch {
                val result = CloudinaryUploader.uploadImageWithBackendFallback(
                    context = context,
                    imageUri = uri,
                    cloudName = BuildConfig.CLOUDINARY_CLOUD_NAME,
                    uploadPreset = BuildConfig.CLOUDINARY_UPLOAD_PRESET
                )
                uploadingMedia = false
                result.fold(
                    onSuccess = { url ->
                        photoUrl = url
                        onShowMessage("Profile photo uploaded! Tap Save Changes.")
                    },
                    onFailure = { e ->
                        onShowMessage(e.localizedMessage ?: "Unable to process selected image")
                    }
                )
            }
        }
    }

    val coverPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            uploadingMedia = true
            scope.launch {
                val result = CloudinaryUploader.uploadImageWithBackendFallback(
                    context = context,
                    imageUri = uri,
                    cloudName = BuildConfig.CLOUDINARY_CLOUD_NAME,
                    uploadPreset = BuildConfig.CLOUDINARY_UPLOAD_PRESET
                )
                uploadingMedia = false
                result.fold(
                    onSuccess = { url ->
                        coverPhotoUrl = url
                        onShowMessage("Cover photo uploaded! Tap Save Changes.")
                    },
                    onFailure = { e ->
                        onShowMessage(e.localizedMessage ?: "Unable to process selected image")
                    }
                )
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
    ) {
        WeSecondaryTopBar("Account & ${strings.editProfile}", onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Profile Photo & Cover Photo
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Profile & Cover Photos", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    if (coverPhotoUrl.isNotBlank()) {
                        val coverReq = rememberWeAppImageRequest(coverPhotoUrl)
                        AsyncImage(
                            model = coverReq,
                            contentDescription = "Cover preview",
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(110.dp)
                                .clip(RoundedCornerShape(12.dp)),
                            contentScale = ContentScale.Crop
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        WeAppAvatar(name = displayName.ifBlank { username }, size = 56.dp, photoUrl = photoUrl)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                            WeAppOutlinedButton(
                                onClick = {
                                    profilePhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                                enabled = !uploadingMedia,
                                isLoading = uploadingMedia,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Filled.PhotoCamera, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Profile Photo")
                            }
                            WeAppOutlinedButton(
                                onClick = {
                                    coverPhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                                enabled = !uploadingMedia,
                                isLoading = uploadingMedia,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Filled.Panorama, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Cover Photo")
                            }
                        }
                    }
                    if (uploadingMedia) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = WePurple)
                    }
                }
            }

            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it.take(50) },
                label = { Text("Full Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("edit_fullname_input")
            )
            OutlinedTextField(
                value = username,
                onValueChange = { username = it.take(30) },
                label = { Text(strings.usernameLabel) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("edit_username_input")
            )
            OutlinedTextField(
                value = email,
                onValueChange = { email = it.take(120) },
                label = { Text(strings.emailLabel) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("edit_email_input")
            )
            EmailVerificationCard(
                email = email,
                isVerified = verifiedEmailAddress?.equals(email.trim(), ignoreCase = true) == true,
                strings = strings,
                currentLanguage = currentUser.language,
                darkSurface = false,
                onVerified = { verifiedEmail, proof ->
                    verifiedEmailAddress = verifiedEmail
                    onEmailVerified(verifiedEmail, proof)
                }
            )
            OutlinedTextField(
                value = bio,
                onValueChange = { bio = it.take(200) },
                label = { Text(strings.bioLabel) },
                maxLines = 3,
                modifier = Modifier.fillMaxWidth().testTag("edit_bio_input")
            )

            // Optional expandable Public Intro Details (hidden by default so Profile shows Photo, Cover, Name, Username, Email, Bio)
            var showIntroDetails by remember { mutableStateOf(false) }
            TextButton(
                onClick = { showIntroDetails = !showIntroDetails },
                modifier = Modifier.testTag("toggle_intro_details_button")
            ) {
                Icon(
                    imageVector = if (showIntroDetails) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = null,
                    tint = WePurple,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (showIntroDetails) "Hide Public Intro Details" else "Edit Public Intro Details (Optional)",
                    color = WePurple,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (showIntroDetails) {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Professional & Public Details",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        OutlinedTextField(
                            value = work,
                            onValueChange = { work = it.take(80) },
                            label = { Text("Creator Category / Work (e.g. Digital creator)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("edit_work_input")
                        )
                        OutlinedTextField(
                            value = education,
                            onValueChange = { education = it.take(80) },
                            label = { Text("Education") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("edit_education_input")
                        )
                        OutlinedTextField(
                            value = city,
                            onValueChange = { city = it.take(60) },
                            label = { Text("City") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("edit_city_input")
                        )
                        OutlinedTextField(
                            value = website,
                            onValueChange = { website = it.take(120) },
                            label = { Text("Website / Link") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("edit_website_input")
                        )
                        OutlinedTextField(
                            value = relationshipStatus,
                            onValueChange = { relationshipStatus = it.take(40) },
                            label = { Text("Relationship Status") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("edit_relationship_input")
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            val savingAccount = isSubmitting || (MainViewModel.ACTION_SAVE_ACCOUNT in loadingActions)
            WeAppGradientButton(
                text = strings.saveChanges,
                enabled = !savingAccount && !uploadingMedia,
                isLoading = savingAccount,
                autoTapLoading = false,
                modifier = Modifier.fillMaxWidth(),
                testTag = "save_account_settings_button",
                onClick = {
                    onSaveAccount(
                        displayName,
                        username,
                        email,
                        currentUser.phone,
                        currentUser.dateOfBirth,
                        currentUser.gender,
                        preservedCountry,
                        preservedState,
                        city,
                        bio,
                        website,
                        work,
                        education,
                        relationshipStatus,
                        photoUrl,
                        coverPhotoUrl
                    )
                }
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}
