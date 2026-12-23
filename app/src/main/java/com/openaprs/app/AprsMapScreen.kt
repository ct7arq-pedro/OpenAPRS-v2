package com.openaprs.app

import android.annotation.SuppressLint
import android.view.MotionEvent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.openaprs.app.data.StationEntity
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker

@SuppressLint("ClickableViewAccessibility")
@Composable
fun AprsMapScreen(stations: List<StationEntity>) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            Configuration.getInstance().userAgentValue = context.packageName
            MapView(context).apply {
                setTileSource(TileSourceFactory.MAPNIK)
                setMultiTouchControls(true)
                controller.setZoom(11.0)
                controller.setCenter(GeoPoint(41.555, -8.785))

                // Impede que o layout pai (Column/Scaffold) intercete os gestos do mapa
                setOnTouchListener { v, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN,
                        MotionEvent.ACTION_POINTER_DOWN -> {
                            v.parent?.requestDisallowInterceptTouchEvent(true)
                        }
                        MotionEvent.ACTION_UP,
                        MotionEvent.ACTION_CANCEL,
                        MotionEvent.ACTION_POINTER_UP -> {
                            v.parent?.requestDisallowInterceptTouchEvent(false)
                        }
                    }
                    false
                }
            }
        },
        update = { mapView ->
            mapView.overlays.clear()
            for (station in stations) {
                val marker = Marker(mapView).apply {
                    position = GeoPoint(station.latitude, station.longitude)
                    title = station.callsign
                    snippet = station.comment
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    // Ícone conforme o primeiro carácter do comentário (símbolo APRS)
                    val sym = station.comment.firstOrNull()
                    icon = when (sym) {
                        '>' -> context.getDrawable(android.R.drawable.ic_menu_directions)
                        '-' -> context.getDrawable(android.R.drawable.ic_menu_myplaces)
                        '[' -> context.getDrawable(android.R.drawable.ic_menu_my_calendar)
                        'b' -> context.getDrawable(android.R.drawable.ic_menu_compass)
                        else -> context.getDrawable(android.R.drawable.ic_menu_mylocation)
                    }
                }
                mapView.overlays.add(marker)
            }
            mapView.invalidate()
        }
    )
}
