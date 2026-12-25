package app.suprnova.core.graph

import app.suprnova.core.secrets.DeviceKeys
import app.suprnova.core.secrets.RealVault
import app.suprnova.core.secrets.Vault

internal fun vaultPart(graph: CoreGraph): Vault = RealVault(
    folder = graph.context.noBackupFilesDir,
    keys = DeviceKeys(),
    // Functions, because Gate itself needs the vault.
    setupFinished = { graph.settings.isSetupFinished() },
    isValid = { pass, purpose -> graph.gate.isValid(pass, purpose) },
    thread = graph.vaultThread,
)
