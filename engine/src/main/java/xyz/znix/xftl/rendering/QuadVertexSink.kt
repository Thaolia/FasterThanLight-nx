package xyz.znix.xftl.rendering

/**
 * Where [Graphics.drawCustomQuads] sends its vertices: four per quad, in
 * the order [BulkColourRenderer] takes them for GL_QUADS.
 */
interface QuadVertexSink {
    fun pushVert(x: Float, y: Float, colour: Colour)
}
