package com.example.permissions

import android.net.Uri

data class PersistedSafGrant(
    val uri: Uri,
    val uriLabel: String,
    val isRead: Boolean,
    val isWrite: Boolean,
    val persistedTime: Long
)

data class PermissionMatrixState(
    val hasUsbHostFeature: Boolean = false,
    val hasNotificationPermission: Boolean = true,
    val requiresNotificationRuntimePrompt: Boolean = false,
    val safGrants: List<PersistedSafGrant> = emptyList()
)
