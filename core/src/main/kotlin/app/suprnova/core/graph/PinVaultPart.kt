package app.suprnova.core.graph

import app.suprnova.core.secrets.PinVault
import app.suprnova.core.secrets.RealVault

/** The same object as the vault, because only one may use the file. */
internal fun pinVaultPart(graph: CoreGraph): PinVault = graph.vault as RealVault
