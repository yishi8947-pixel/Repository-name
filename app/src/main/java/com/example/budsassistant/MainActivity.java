package com.example.budsassistant;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.*;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public class MainActivity extends Activity {
  private AudioManager audio;
  private TextView status, devices, route, mic;
  private SeekBar volume;
  private Earback earback;
  private int bg=0xFF0B0D10, panel=0xFF171B21, accent=0xFF8BD5CA, muted=0xFF9AA4B2;

  @Override public void onCreate(Bundle b) {
    super.onCreate(b);
    audio=(AudioManager)getSystemService(AUDIO_SERVICE);
    getWindow().setStatusBarColor(bg); getWindow().setNavigationBarColor(bg);
    LinearLayout root=new LinearLayout(this); root.setOrientation(1); root.setPadding(22,24,22,24); root.setBackgroundColor(bg);
    ScrollView scroll=new ScrollView(this); scroll.addView(root);
    TextView brand=text("BUDS ASSISTANT",12,accent); root.addView(brand);
    root.addView(text("耳机助手",30,0xFFFFFFFF));
    root.addView(text("蓝牙音频 · 路由 · 耳返诊断",13,muted));
    devices=text("正在读取音频设备…",14,0xFFFFFFFF); addCard(root,"连接设备",devices);
    route=text("通信路由：读取中",14,0xFFFFFFFF); mic=text("麦克风输入：读取中",14,0xFFFFFFFF);
    LinearLayout diag=new LinearLayout(this); diag.setOrientation(1);
    diag.addView(route); diag.addView(mic);
    Button refresh=button("重新检测音频设备"); refresh.setOnClickListener(v->refreshDevices()); diag.addView(refresh); addCard(root,"麦克风与诊断",diag);
    LinearLayout live=new LinearLayout(this); live.setOrientation(1);
    TextView explain=text("使用系统通话音频通道进行本地耳返。实际效果取决于耳机和手机蓝牙音频路由。",13,muted); live.addView(explain);
    volume=new SeekBar(this); volume.setMax(100); volume.setProgress(25); live.addView(volume);
    Button start=button("启动耳返"); live.addView(start);
    Button stop=button("停止耳返"); live.addView(stop);
    start.setOnClickListener(v->startEarback()); stop.setOnClickListener(v->stopEarback());
    volume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
      public void onProgressChanged(SeekBar s,int p,boolean u){if(earback!=null)earback.setVolume(p/100f);}
      public void onStartTrackingTouch(SeekBar s){} public void onStopTrackingTouch(SeekBar s){}
    });
    addCard(root,"实时耳返",live);
    status=text("状态：就绪",12,muted); root.addView(status);
    root.addView(text("MVP 0.2.0 · 本地处理，不保存录音",11,muted));
    setContentView(scroll); refreshDevices();
  }
  private TextView text(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setPadding(0,5,0,8);return t;}
  private Button button(String s){Button b=new Button(this);b.setText(s);return b;}
  private void addCard(LinearLayout root,String title,View content){
    LinearLayout card=new LinearLayout(this);card.setOrientation(1);card.setPadding(18,14,18,14);card.setBackgroundColor(panel);
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,16,0,0);root.addView(card,lp);
    TextView h=text(title,17,accent);card.addView(h);card.addView(content);
  }
  private void refreshDevices(){
    AudioDeviceInfo[] ds=audio.getDevices(AudioManager.GET_DEVICES_ALL);
    StringBuilder out=new StringBuilder(); StringBuilder in=new StringBuilder(); String bt="未检测到蓝牙耳机";
    for(AudioDeviceInfo d:ds){
      String name=d.getProductName()+" · "+typeName(d.getType());
      if(d.isSink()){out.append(name).append("\n");if(d.getType()==AudioDeviceInfo.TYPE_BLUETOOTH_A2DP||d.getType()==AudioDeviceInfo.TYPE_BLUETOOTH_SCO||(Build.VERSION.SDK_INT>=29&&d.getType()==AudioDeviceInfo.TYPE_BLE_HEADSET))bt=d.getProductName().toString();}
      if(d.isSource())in.append(name).append("\n");
    }
    devices.setText("设备："+bt+"\n\n音频输出：\n"+(out.length()==0?"未检测到":out)+"\n可用输入：\n"+(in.length()==0?"未检测到":in));
    if(Build.VERSION.SDK_INT>=31){AudioDeviceInfo c=audio.getCommunicationDevice();route.setText("通信路由："+(c==null?"系统默认 / 未指定":c.getProductName()+" · "+typeName(c.getType())));}
    else route.setText("通信路由：当前系统 API 不支持查询");
    mic.setText("麦克风输入候选："+(in.length()==0?"暂无":in.toString()));
  }
  private String typeName(int t){
    if(t==AudioDeviceInfo.TYPE_BLUETOOTH_SCO)return "蓝牙通话";
    if(t==AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)return "蓝牙媒体";
    if(t==AudioDeviceInfo.TYPE_BUILTIN_MIC)return "手机麦克风";
    if(t==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)return "手机扬声器";
    if(t==AudioDeviceInfo.TYPE_WIRED_HEADSET)return "有线耳机";
    if(Build.VERSION.SDK_INT>=29&&t==AudioDeviceInfo.TYPE_BLE_HEADSET)return "蓝牙 LE 耳机";
    return "音频设备";
  }
  private void startEarback(){
    if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
      requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO,Manifest.permission.BLUETOOTH_CONNECT},77);status.setText("状态：请授予麦克风和蓝牙权限后重新启动");return;
    }
    if(Build.VERSION.SDK_INT<31){status.setText("状态：系统不支持通信设备路由");return;}
    stopEarback();
    try{earback=new Earback(this);String err=earback.start(volume.getProgress()/100f);if(err!=null){earback=null;status.setText("状态："+err);}else status.setText("状态：耳返已启动，请先低音量测试");}
    catch(Exception e){stopEarback();status.setText("状态：启动失败 - "+e.getMessage());}
    refreshDevices();
  }
  private void stopEarback(){if(earback!=null){earback.stop();earback=null;}if(status!=null)status.setText("状态：耳返已停止");}
  @Override protected void onDestroy(){stopEarback();super.onDestroy();}

  private static class Earback{
    final AudioManager am; final AtomicBoolean running=new AtomicBoolean(false); AudioRecord rec; AudioTrack track; Thread thread; int oldMode; boolean routed;
    Earback(Context c){am=(AudioManager)c.getSystemService(Context.AUDIO_SERVICE);}
    String start(float vol){
      AudioDeviceInfo bt=null;
      for(AudioDeviceInfo d:am.getAvailableCommunicationDevices())if(d.getType()==AudioDeviceInfo.TYPE_BLUETOOTH_SCO||(Build.VERSION.SDK_INT>=29&&d.getType()==AudioDeviceInfo.TYPE_BLE_HEADSET)){bt=d;break;}
      if(bt==null)return "系统未提供蓝牙通话麦克风路由，请确认耳机支持通话";
      oldMode=am.getMode();am.setMode(AudioManager.MODE_IN_COMMUNICATION);routed=am.setCommunicationDevice(bt);
      if(!routed){am.setMode(oldMode);return "系统拒绝切换蓝牙通信路由";}
      int rate=16000, minIn=AudioRecord.getMinBufferSize(rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT), minOut=AudioTrack.getMinBufferSize(rate,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT);
      if(minIn<=0||minOut<=0){stop();return "设备不支持请求的音频格式";}
      int size=Math.max(Math.max(minIn,minOut),rate/5);
      AudioFormat inf=new AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build();
      AudioFormat outf=new AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build();
      rec=new AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION).setAudioFormat(inf).setBufferSizeInBytes(size).build();
      AudioAttributes attr=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
      track=new AudioTrack.Builder().setAudioAttributes(attr).setAudioFormat(outf).setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(size).build();
      if(rec.getState()!=AudioRecord.STATE_INITIALIZED||track.getState()!=AudioTrack.STATE_INITIALIZED){stop();return "录音或播放初始化失败";}
      AudioDeviceInfo[] inputs=am.getDevices(AudioManager.GET_DEVICES_INPUTS);
      for(AudioDeviceInfo d:inputs)if(d.getType()==AudioDeviceInfo.TYPE_BLUETOOTH_SCO||(Build.VERSION.SDK_INT>=29&&d.getType()==AudioDeviceInfo.TYPE_BLE_HEADSET)){rec.setPreferredDevice(d);break;}
      setVolume(vol);running.set(true);rec.startRecording();track.play();
      thread=new Thread(()->{short[] buf=new short[size/2];while(running.get()){int n=rec.read(buf,0,buf.length,AudioRecord.READ_BLOCKING);if(n>0&&running.get())track.write(buf,0,n,AudioTrack.WRITE_BLOCKING);else if(n<0)running.set(false);}},"Buds-Earback");thread.start();return null;
    }
    void setVolume(float v){if(track!=null)track.setVolume(Math.max(0,Math.min(1,v)));}
    void stop(){running.set(false);try{if(rec!=null)rec.stop();}catch(Exception e){}try{if(track!=null){track.pause();track.flush();track.stop();}}catch(Exception e){}try{if(thread!=null)thread.join(300);}catch(Exception e){}if(rec!=null)rec.release();if(track!=null)track.release();rec=null;track=null;thread=null;if(Build.VERSION.SDK_INT>=31&&routed)am.clearCommunicationDevice();routed=false;am.setMode(oldMode);}
  }
}