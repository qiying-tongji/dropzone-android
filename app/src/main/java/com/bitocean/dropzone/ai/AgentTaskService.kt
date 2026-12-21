// 前台服务仅保护用户主动发起的本机资料处理；通知可返回或停止，结束即释放唤醒锁。
package com.bitocean.dropzone.ai

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import com.bitocean.dropzone.DropZoneApplication
import com.bitocean.dropzone.MainActivity
import com.bitocean.dropzone.R

class AgentTaskService : Service() {
    private var wake:PowerManager.WakeLock?=null
    override fun onCreate() {
        super.onCreate()
        val manager=getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("memory-assistant",getString(R.string.agent_title),NotificationManager.IMPORTANCE_LOW))
        val open=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java)
            .putExtra("open_assistant",true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop=PendingIntent.getService(this,1,Intent(this,AgentTaskService::class.java).setAction("STOP"),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        startForeground(72,Notification.Builder(this,"memory-assistant").setSmallIcon(R.drawable.ic_sands)
            .setContentTitle(getString(R.string.agent_background_title)).setContentText(getString(R.string.agent_background_text))
            .setContentIntent(open).setOngoing(true).addAction(Notification.Action.Builder(null,getString(R.string.agent_stop),stop).build()).build())
        wake=getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"DropZone:assistant").apply { acquire(180_000) }
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(intent?.action=="STOP") {
            (application as DropZoneApplication).container.conversationTask.stop()
            stopSelf()
        }
        return START_NOT_STICKY
    }
    override fun onDestroy() {
        wake?.takeIf { it.isHeld }?.release();wake=null
        super.onDestroy()
    }
    override fun onBind(intent:Intent?):IBinder?=null
    companion object {
        fun update(context:Context,running:Boolean) {
            val intent=Intent(context,AgentTaskService::class.java)
            if(running)context.startForegroundService(intent) else context.stopService(intent)
        }
    }
}
