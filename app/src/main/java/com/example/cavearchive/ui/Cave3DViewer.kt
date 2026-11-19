package com.cavearchive.app.ui

import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

data class Point3D(val x: Float, val y: Float, val z: Float)
data class Line3D(val start: Point3D, val end: Point3D)

class Cave3DRenderer(private val lines: List<Line3D>) : GLSurfaceView.Renderer {
    private val mvpMatrix = FloatArray(16)
    private val projectionMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)

    private var vertexBuffer: FloatBuffer? = null

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0.05f, 0.05f, 0.08f, 1.0f)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)

        val coordsList = mutableListOf<Float>()
        lines.forEach { line ->
            coordsList.add(line.start.x); coordsList.add(line.start.y); coordsList.add(line.start.z)
            coordsList.add(line.end.x); coordsList.add(line.end.y); coordsList.add(line.end.z)
        }

        val coordsArray = coordsList.toFloatArray()
        val bb = ByteBuffer.allocateDirect(coordsArray.size * 4)
        bb.order(ByteOrder.nativeOrder())
        vertexBuffer = bb.asFloatBuffer().apply {
            put(coordsArray)
            position(0)
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height)
        val ratio = width.toFloat() / height
        Matrix.frustumM(projectionMatrix, 0, -ratio, ratio, -1f, 1f, 3f, 500f)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        Matrix.setLookAtM(viewMatrix, 0, 0f, 50f, 100f, 0f, 0f, 0f, 0f, 1f, 0f)
        Matrix.multiplyMM(mvpMatrix, 0, projectionMatrix, 0, viewMatrix, 0)
    }
}

@Composable
fun Cave3DViewerDialog(
    lines: List<Line3D>,
    onDismiss: () -> Unit
) {
    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            factory = { context ->
                GLSurfaceView(context).apply {
                    setEGLContextClientVersion(3)
                    setRenderer(Cave3DRenderer(lines))
                }
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}
