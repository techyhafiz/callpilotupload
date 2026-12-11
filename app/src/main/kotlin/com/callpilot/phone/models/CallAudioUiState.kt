package com.callpilot.phone.models

data class AudioEndpointOption(
    val id: String,
    val label: String,
    val route: AudioRoute,
    val isSelected: Boolean,
)

data class CallAudioUiState(
    val activeRoute: AudioRoute = AudioRoute.EARPIECE,
    val isMuted: Boolean = false,
    val availableEndpoints: List<AudioEndpointOption> = emptyList(),
)
