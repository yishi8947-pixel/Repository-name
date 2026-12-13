package com.example.budsassistant

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.*
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

private val Bg = Color(0xFF0B0D10)
private val Panel = Color(0xFF171B21)
private val Accent = Color(0xFF8BD5CA)
private val Muted = Color(0xFF9AA4B2)

class MainActivity : ComponentActivity() {
    private var engine: EarbackEngine? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            BudsApp(
                onStart = { v ->
                    if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
                        "尚未授予麦克风权限"
                    else try {
                        stopEarback()
                        val e = EarbackEngine(this)
                        val result = e.start(v)
                        if (result == null) { engine = e; "耳返已启动，请先低音量测试。" } else result
                    } catch (x: Exception) { "启动失败：${x.message ?: "音频设备不可用"}" }
                },
                onStop = { stopEarback() },
                onVolume = { engine?.setVolume(it) }
            )
        }
    }
    private fun stopEarback() { engine?.stop(); engine = null }
    override fun onDestroy() { stopEarback(); super.onDestroy() }
}

private data class Snapshot(val outputs: List<String>, val inputs: List<String>, val communication: String, val btName: String?)
private fun readSnapshot(context: Context): Snapshot {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val devices = am.getDevices(AudioManager.GET_DEVICES_ALL)
    fun label(d: AudioDeviceInfo): String {
        val type = when (d.type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "蓝牙通话设备"
            AudioDeviceInfo.TYPE_BLE_HEADSET -> "蓝牙 LE 耳机"
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "蓝牙媒体耳机"
            AudioDeviceInfo.TYPE_BUILTIN_MIC -> "手机内置麦克风"
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "手机扬声器"
            AudioDeviceInfo.TYPE_WIRED_HEADSET -> "有线耳机"
            AudioDeviceInfo.TYPE_USB_HEADSET -> "USB 耳机"
            else -> "音频设备"
        }
        return "${d.productName} · $type"
    }
    val bt = devices.firstOrNull { it.isSink && it.type in listOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET) }
    val comm = if (Build.VERSION.SDK_INT >= 31) am.communicationDevice?.let(::label) ?: "系统默认 / 未指定" else "当前系统不支持通信设备查询"
    return Snapshot(devices.filter { it.isSink }.map(::label).distinct(), devices.filter { it.isSource }.map(::label).distinct(), comm, bt?.productName?.toString())
}

private class EarbackEngine(private val context: Context) {
    private val running = AtomicBoolean(false)
    private var thread: Thread? = null
    private var recorder: AudioRecord? = null
    private var player: AudioTrack? = null
    private val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var previousMode = AudioManager.MODE_NORMAL
    private var routed = false

    fun start(volume: Float): String? {
        if (Build.VERSION.SDK_INT < 31) return "系统缺少通信设备路由 API。"
        val bt = am.availableCommunicationDevices.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
        } ?: return "系统未提供蓝牙通话麦克风路由。请确认耳机已连接并支持通话。"
        previousMode = am.mode
        am.mode = AudioManager.MODE_IN_COMMUNICATION
        routed = am.setCommunicationDevice(bt)
        if (!routed) { am.mode = previousMode; return "系统拒绝切换蓝牙通信路由。" }

        val rate = 16000
        val inputMin = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val outputMin = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (inputMin <= 0 || outputMin <= 0) { stop(); return "设备不支持请求的音频格式。" }
        val size = max(max(inputMin, outputMin), rate / 5)
        val inputFormat = AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
        val outputFormat = AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
        val rec = AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION).setAudioFormat(inputFormat).setBufferSizeInBytes(size).build()
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        val track = AudioTrack.Builder().setAudioAttributes(attrs).setAudioFormat(outputFormat).setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(size).build()
        if (rec.state != AudioRecord.STATE_INITIALIZED || track.state != AudioTrack.STATE_INITIALIZED) {
            rec.release(); track.release(); stop(); return "录音或播放初始化失败。"
        }
        rec.preferredDevice = am.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
        }
        track.setVolume(volume.coerceIn(0f, 1f))
        recorder = rec; player = track
        running.set(true); rec.startRecording(); track.play()
        thread = Thread {
            val data = ShortArray(size / 2)
            while (running.get()) {
                val n = try { rec.read(data, 0, data.size, AudioRecord.READ_BLOCKING) } catch (_: Exception) { -1 }
                if (n > 0 && running.get()) try { track.write(data, 0, n, AudioTrack.WRITE_BLOCKING) } catch (_: Exception) { running.set(false) }
                else if (n < 0) running.set(false)
            }
        }.apply { name = "Buds-Earback"; start() }
        return null
    }
    fun setVolume(v: Float) { player?.setVolume(v.coerceIn(0f, 1f)) }
    fun stop() {
        running.set(false)
        try { recorder?.stop() } catch (_: Exception) {}
        try { player?.pause(); player?.flush(); player?.stop() } catch (_: Exception) {}
        thread?.join(300)
        recorder?.release(); player?.release()
        recorder = null; player = null; thread = null
        if (Build.VERSION.SDK_INT >= 31 && routed) am.clearCommunicationDevice()
        routed = false
        am.mode = previousMode
    }
}

@Composable
private fun BudsApp(onStart: (Float) -> String, onStop: () -> Unit, onVolume: (Float) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var snapshot by remember { mutableStateOf(readSnapshot(context)) }
    var active by remember { mutableStateOf(false) }
    var volume by remember { mutableFloatStateOf(0.25f) }
    var status by remember { mutableStateOf("就绪") }
    var permission by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permission = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        snapshot = readSnapshot(context)
        status = if (permission) "权限已更新，请再次开启耳返" else "麦克风权限未授予"
    }
    MaterialTheme(colorScheme = darkColorScheme(background = Bg, surface = Panel, primary = Accent, onBackground = Color.White, onSurface = Color.White, secondary = Muted)) {
        Surface(Modifier.fillMaxSize(), color = Bg) {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(top = 28.dp, bottom = 30.dp)) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("BUDS ASSISTANT", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                            Text("耳机助手", fontSize = 29.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            Text("蓝牙音频 · 路由 · 耳返诊断", color = Muted, fontSize = 13.sp)
                        }
                        IconButton(onClick = { snapshot = readSnapshot(context); status = "设备信息已刷新" }) { Icon(Icons.Default.Refresh, "刷新", tint = Accent) }
                    }
                }
                item {
                    PanelCard("连接设备", { Icon(Icons.Default.Bluetooth, null, tint = Accent) }) {
                        Text(snapshot.btName ?: "未检测到蓝牙耳机", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                        Text("信息来自系统音频设备列表；未显示时请先在系统蓝牙设置中连接耳机。", color = Muted, fontSize = 12.sp)
                        Info("音频输出", snapshot.outputs.joinToString("\n").ifBlank { "未检测到输出设备" })
                        Info("可用输入", snapshot.inputs.joinToString("\n").ifBlank { "未检测到输入设备" })
                        Info("通信路由", snapshot.communication)
                    }
                }
                item {
                    PanelCard("实时耳返", { Icon(Icons.Default.GraphicEq, null, tint = Accent) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(if (active) "耳返运行中" else "耳返已关闭", fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                                Text("使用通话音源；实际延迟取决于耳机和系统音频路由。", color = Muted, fontSize = 12.sp)
                            }
                            Switch(checked = active, onCheckedChange = { enable ->
                                if (enable) {
                                    if (!permission) {
                                        permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.BLUETOOTH_CONNECT))
                                        status = "请授予权限后再次开启耳返"
                                    } else {
                                        val result = onStart(volume); active = result.startsWith("耳返已启动"); status = result
                                    }
                                } else { onStop(); active = false; status = "耳返已停止" }
                            })
                        }
                        Text("耳返音量 ${(volume * 100).toInt()}%", color = Accent, fontSize = 13.sp)
                        Slider(value = volume, onValueChange = { volume = it; onVolume(it) }, valueRange = 0f..1f)
                        Text("建议先调低音量，避免啸叫或突发高音量。", color = Muted, fontSize = 11.sp)
                    }
                }
                item {
                    PanelCard("麦克风与诊断", { Icon(Icons.Default.Mic, null, tint = Accent) }) {
                        Info("麦克风权限", if (permission) "已授权" else "未授权")
                        Info("输入设备候选", snapshot.inputs.joinToString("；").ifBlank { "暂无" })
                        Info("当前通信输出", snapshot.communication)
                        Text("诊断建议", fontWeight = FontWeight.SemiBold)
                        Text("• 通话时检查系统通信路由是否显示蓝牙设备。\n• 若只有媒体输出、没有蓝牙输入，可能未建立通话麦克风通道。\n• 延迟明显时，关闭耳返并重新连接耳机后对比。\n• 本版本不读取其他 App 的私有通话音频。", color = Muted, fontSize = 12.sp, lineHeight = 19.sp)
                        Button(onClick = { snapshot = readSnapshot(context); status = "已重新读取系统音频设备" }, modifier = Modifier.fillMaxWidth()) { Text("重新检测音频设备") }
                    }
                }
                item {
                    Text("状态：$status", color = Muted, fontSize = 12.sp)
                    Text("MVP 0.1.0 · 本地处理，不保存录音", color = Color(0xFF657080), fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun PanelCard(title: String, icon: @Composable () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { icon(); Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
            content()
        }
    }
}
@Composable
private fun Info(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = Muted, fontSize = 11.sp)
        Text(value, color = Color.White, fontSize = 13.sp, lineHeight = 18.sp)
    }
}
