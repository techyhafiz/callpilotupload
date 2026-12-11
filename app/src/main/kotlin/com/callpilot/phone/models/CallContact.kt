package com.callpilot.phone.models

// a simpler Contact model containing just info needed at the call screen
data class CallContact(val name: String, val photoUri: String, val number: String, val numberLabel: String)
