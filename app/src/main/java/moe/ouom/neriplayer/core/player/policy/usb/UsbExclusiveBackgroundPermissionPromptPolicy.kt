package moe.ouom.neriplayer.core.player.policy.usb

internal fun shouldPromptForUsbExclusiveBackgroundPermission(
    usbExclusiveEnabled: Boolean,
    appResumed: Boolean,
    promptSuppressed: Boolean,
    backgroundBehaviorAllowed: Boolean,
    promptHandledInCurrentSession: Boolean,
    triggeredByUserEnable: Boolean = true
): Boolean {
    return usbExclusiveEnabled &&
        triggeredByUserEnable &&
        appResumed &&
        !promptSuppressed &&
        !backgroundBehaviorAllowed &&
        !promptHandledInCurrentSession
}
