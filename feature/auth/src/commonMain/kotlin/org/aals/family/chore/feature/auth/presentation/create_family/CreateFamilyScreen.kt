package org.aals.family.chore.feature.auth.presentation.create_family

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.create_family_action
import familychore.core.generated.resources.create_family_name_label
import familychore.core.generated.resources.create_family_nickname_label
import familychore.core.generated.resources.create_family_pin_confirm_label
import familychore.core.generated.resources.create_family_pin_label
import familychore.core.generated.resources.create_family_title
import org.aals.family.chore.core.presentation.ObserveAsEvents
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.ui.tooling.preview.Preview
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun CreateFamilyRoot(
    onNavigateBack: () -> Unit,
    onFamilyCreated: () -> Unit,
    viewModel: CreateFamilyViewModel = koinViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    ObserveAsEvents(viewModel.events) { event ->
        when (event) {
            CreateFamilyEvent.FamilyCreated -> onFamilyCreated()
            CreateFamilyEvent.NavigateBack -> onNavigateBack()
        }
    }

    when (val current = state) {
        is CreateFamilyState.Content -> CreateFamilyScreen(
            state = current,
            onAction = viewModel::onAction
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateFamilyScreen(
    state: CreateFamilyState.Content,
    onAction: (CreateFamilyAction) -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(Res.string.create_family_title)) },
                navigationIcon = {
                    IconButton(onClick = { onAction(CreateFamilyAction.OnBackClick) }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = null
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(32.dp))
            OutlinedTextField(
                value = state.familyName,
                onValueChange = { onAction(CreateFamilyAction.OnFamilyNameChange(it)) },
                label = { Text(stringResource(Res.string.create_family_name_label)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                isError = state.familyNameError != null,
                supportingText = state.familyNameError?.let { { Text(it.asString()) } }
            )
            Spacer(modifier = Modifier.height(16.dp))
            OutlinedTextField(
                value = state.parentNickname,
                onValueChange = { onAction(CreateFamilyAction.OnParentNicknameChange(it)) },
                label = { Text(stringResource(Res.string.create_family_nickname_label)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                isError = state.nicknameError != null,
                supportingText = state.nicknameError?.let { { Text(it.asString()) } }
            )
            Spacer(modifier = Modifier.height(16.dp))
            OutlinedTextField(
                value = state.pin,
                onValueChange = { onAction(CreateFamilyAction.OnPinChange(it)) },
                label = { Text(stringResource(Res.string.create_family_pin_label)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                isError = state.pinError != null,
                supportingText = state.pinError?.let { { Text(it.asString()) } }
            )
            Spacer(modifier = Modifier.height(16.dp))
            OutlinedTextField(
                value = state.pinConfirmation,
                onValueChange = { onAction(CreateFamilyAction.OnPinConfirmationChange(it)) },
                label = { Text(stringResource(Res.string.create_family_pin_confirm_label)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                isError = state.pinConfirmationError != null,
                supportingText = state.pinConfirmationError?.let { { Text(it.asString()) } }
            )
            Spacer(modifier = Modifier.height(32.dp))
            if (state.isLoading) {
                CircularProgressIndicator()
            } else {
                Button(
                    onClick = { onAction(CreateFamilyAction.OnCreateClick) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(Res.string.create_family_action))
                }
            }
            if (state.error != null) {
                Text(
                    text = state.error.asString(),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 16.dp)
                )
            }
        }
    }
}

@Composable
@Preview
fun CreateFamilyScreenPreview() {
    MaterialTheme {
        CreateFamilyScreen(
            state = CreateFamilyState.Content(),
            onAction = {}
        )
    }
}

