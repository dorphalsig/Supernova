package app.suprnova.core.graph

import app.suprnova.core.catalog.RealReferenceReader
import app.suprnova.core.catalog.ReferenceReader

internal fun referenceReaderPart(graph: CoreGraph): ReferenceReader = RealReferenceReader()
