package app.suprnova.core.graph

import app.suprnova.core.secrets.RealVault
import app.suprnova.core.secrets.SecretReader

/** The same object as the vault, because only one may use the file. */
internal fun secretReaderPart(graph: CoreGraph): SecretReader = graph.vault as RealVault
