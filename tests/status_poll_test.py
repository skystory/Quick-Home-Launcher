#!/usr/bin/env python3
"""실제 ApStatus 를 가짜 Handler·시계·root 명령으로 돌려, root 실행 횟수와 표시까지 걸린 시간을 확인한다. 차는 필요 없다."""
import os
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
SDK = os.environ['PLATFORM_JAR']
APP = 'io/github/skystory/quickhomelauncher'
FAKES = {
'android/os/SystemClock.java': '''package android.os;
public class SystemClock { public static volatile long now; public static long elapsedRealtime(){return now;} public static long uptimeMillis(){return now;} }''',
'android/content/Context.java': '''package android.content;
public class Context { public static final int MODE_PRIVATE=0; public static final String WIFI_SERVICE="wifi";
 public Object getSystemService(String name){return null;} public SharedPreferences getSharedPreferences(String name,int mode){return null;} }''',
'android/os/Looper.java': 'package android.os; public class Looper { public static Looper getMainLooper(){return null;} }',
'android/os/Handler.java': '''package android.os;
import java.util.*;
/** 시각 순서대로 꺼내 실행하는 화면 스레드 */
public class Handler {
 private static final class Task { Runnable work; long at, order; }
 private static final List<Task> tasks=new ArrayList<>(); private static long orders;
 public Handler(){} public Handler(Looper looper){}
 public boolean post(Runnable work){return postDelayed(work,0);}
 public boolean postDelayed(Runnable work,long delay){synchronized(tasks){Task t=new Task();t.work=work;t.at=SystemClock.now+delay;t.order=orders++;tasks.add(t);return true;}}
 public void removeCallbacks(Runnable work){synchronized(tasks){for(Iterator<Task> i=tasks.iterator();i.hasNext();)if(i.next().work==work)i.remove();}}
 /** 다음 일을 꺼낸다. end 까지 할 일이 없으면 null */
 public static Runnable next(long end){synchronized(tasks){Task first=null;for(Task t:tasks)if(first==null||t.at<first.at||t.at==first.at&&t.order<first.order)first=t;
  if(first==null||first.at>end)return null;tasks.remove(first);SystemClock.now=Math.max(SystemClock.now,first.at);return first.work;}}
}''',
APP + '/Wallpaper.java': 'package io.github.skystory.quickhomelauncher; class Wallpaper { static boolean restoredSwitch(String name){return false;} }',
APP + '/EventLog.java': '''package io.github.skystory.quickhomelauncher;
class EventLog { static final StringBuffer text=new StringBuffer(); static void write(String tag,String line){text.append(SystemClockText.now()).append(tag).append(": ").append(line).append('\\n');} }
class SystemClockText { static String now(){return android.os.SystemClock.now/1000+"초 ";} }''',
APP + '/BootBoost.java': 'package io.github.skystory.quickhomelauncher; class BootBoost { static void background(String name, Runnable work){work.run();} }',
APP + '/PhoneWatch.java': 'package io.github.skystory.quickhomelauncher; class PhoneWatch { static String projection=""; static String projection(){return projection;} }',
APP + '/LauncherApplication.java': '''package io.github.skystory.quickhomelauncher;
class LauncherApplication { static String systemProperty(String name){return "1;"+android.os.SystemClock.now+";wait;off;off;0";} }''',
APP + '/RootCommand.java': '''package io.github.skystory.quickhomelauncher;
class RootCommand { static final String PACKAGE_DIR="/package"; static int runs; static volatile boolean broken, daemon=true, hang;
 static String run(String command,long timeout){
  runs++; android.os.SystemClock.now+=hang?4000:300; if(broken||hang)return "";
  return "boot="+StatusPollCheck.BOOT+"\\nstamp="+android.os.SystemClock.now/1000+"\\ndanpung=yes\\ndriver=yes\\nservice=yes\\ndaemon="+(daemon?"yes\\ndaemon_pid=812":"no")
   +"\\nwlan="+(StatusPollCheck.wifi.exists()?"yes":"no\\ndongle=no")+"\\nsnapshot=yes\\nap_state=13\\nap_mode=2\\nacc_off=0\\naa_link=없음\\ncomplete=yes\\n";}
}''',
APP + '/StatusPollCheck.java': '''package io.github.skystory.quickhomelauncher;
import android.os.*; import java.io.*; import java.lang.reflect.*; import java.util.*;
public class StatusPollCheck {
 static String BOOT; static File wifi, daemon; static ApStatus status; static int redraws; static String shown=""; static long shownAt;
 static final List<String> problems=new ArrayList<>();
 static void check(boolean passed,String name){if(!passed){problems.add(name);System.out.println("문제: "+name);}}
 /** 화면 스레드를 시각 end 까지 돌린다. 작업 스레드가 끝나기를 기다렸다가 다음 일을 한다. */
 static void runUntil(long end)throws Exception{
  Field worker=ApStatus.class.getDeclaredField("worker");worker.setAccessible(true);
  while(true){Thread t=(Thread)worker.get(status);if(t!=null)t.join();Runnable work=Handler.next(end);if(work==null)break;work.run();}
  SystemClock.now=Math.max(SystemClock.now,end);
 }
 static void open(long at)throws Exception{
  if(status!=null)status.stop();
  SystemClock.now=at;RootCommand.runs=0;redraws=0;
  status=new ApStatus(new FakeContext(),new Runnable(){public void run(){redraws++;String s=status==null?"":status.report().state+"/"+status.report().reason;if(!s.equals(shown)){shown=s;shownAt=SystemClock.now;}}});
  Field hints=ApStatus.class.getDeclaredField("hints");hints.setAccessible(true);
  hints.set(status,new DongleHint.Reader(wifi.getParentFile(),new File(wifi.getParentFile(),"none"),daemon.getParentFile().getParentFile()));
  status.start();
 }
 static class FakeContext extends android.content.Context{
  public android.content.SharedPreferences getSharedPreferences(String name,int mode){
   return (android.content.SharedPreferences)Proxy.newProxyInstance(StatusPollCheck.class.getClassLoader(),new Class<?>[]{android.content.SharedPreferences.class},new InvocationHandler(){
    public Object invoke(Object p,Method m,Object[] a){return m.getName().equals("getBoolean")?a[1]:null;}});}
 }
 public static void main(String[] args)throws Exception{
  File base=new File(args[0]);wifi=new File(base,"net/wlan0");daemon=new File(base,"proc/812/cmdline");
  BOOT=new BufferedReader(new FileReader("/proc/sys/kernel/random/boot_id")).readLine();
  long minute=60000,opened=600000;

  open(opened);runUntil(opened+10*minute);
  System.out.println("10분: root "+RootCommand.runs+"번, 아이콘 다시 그리기 "+redraws+"번");
  check(RootCommand.runs<=20,"root 횟수 "+RootCommand.runs);
  check(redraws<=50,"아이콘을 예전(약 48번)보다 자주 다시 그리지 않음 "+redraws);
  check(shown.equals("IDLE/idle"),shown);

  // 동글을 뽑고 다시 꽂음. 뽑는 때를 0.7초씩 옮겨 본다
  long slowest=0;
  for(long delay=100;delay<130000;delay+=700){
   open(opened);runUntil(opened+delay);wifi.delete();long changedAt=SystemClock.now;runUntil(changedAt+20000);
   check(shown.equals("UNRECOGNIZED/dongle-absent"),"동글 빠짐 "+delay+" "+shown);slowest=Math.max(slowest,shownAt-changedAt);
   wifi.mkdir();changedAt=SystemClock.now;runUntil(changedAt+20000);
   check(shown.equals("IDLE/idle"),"다시 꽂음 "+shown);slowest=Math.max(slowest,shownAt-changedAt);}
  System.out.println("동글 빠짐·꽂힘 표시: 최대 "+slowest/1000.0+"초");check(slowest<=6000,"동글 표시 "+slowest);

  // 데몬이 멈춤: 준비 중 → 60초 뒤 서비스 멈춤 → 다시 살아나면 정상
  for(int visible=1;visible>=0;visible--){
   slowest=0;
   for(long delay=100;delay<250000;delay+=(visible==1?7700:1300)){
    RootCommand.daemon=true;if(visible==1)Files.write(daemon);else daemon.delete();
    open(opened);runUntil(opened+delay);RootCommand.daemon=false;daemon.delete();long stoppedAt=SystemClock.now;runUntil(stoppedAt+62000);
    check(shown.equals("WAITING/daemon-start")||shown.equals("STOPPED/daemon-stopped"),"데몬 멈춤 "+shown);
    if(shown.equals("WAITING/daemon-start"))slowest=Math.max(slowest,shownAt-stoppedAt);}
   System.out.println("데몬 멈춤 표시("+(visible==1?"프로세스가 보임":"보이지 않음")+"): 최대 "+slowest/1000.0+"초");check(slowest<=(visible==1?6000:60000),"데몬 표시 "+slowest);
  }
  runUntil(SystemClock.now+10*minute);check(shown.equals("STOPPED/daemon-stopped"),"60초 뒤 멈춤 "+shown);
  RootCommand.daemon=true;long revivedAt=SystemClock.now+1;runUntil(revivedAt+minute);
  check(shown.equals("IDLE/idle"),"되살아남 "+shown);
  System.out.println("멈춘 데몬이 되살아난 것 표시: "+(shownAt-revivedAt)/1000.0+"초");check(shownAt-revivedAt<=21000,"되살아난 것을 늦게 표시 "+(shownAt-revivedAt));

  // root 명령이 한동안 응답하지 않다가 돌아옴
  for(int kind=0;kind<2;kind++){
   RootCommand.broken=kind==0;RootCommand.hang=kind==1;open(opened);runUntil(opened+5*minute);check(shown.equals("UNKNOWN/"),"못 읽음 "+shown);
   int failedRuns=RootCommand.runs;
   RootCommand.broken=RootCommand.hang=false;long backAt=SystemClock.now+1;runUntil(backAt+minute+20000);
   check(shown.equals("IDLE/idle"),"돌아옴 "+shown);
   System.out.println("root 응답이 돌아온 뒤 표시: "+(shownAt-backAt)/1000.0+"초(응답이 없던 5분 동안 "+failedRuns+"번)");check(shownAt-backAt<=21000,"돌아온 것을 늦게 표시 "+(shownAt-backAt));}

  // 닫으면 멈추고, 열거나 설정을 바꾸면 바로 한 번
  status.stop();int runs=RootCommand.runs;runUntil(SystemClock.now+5*minute);check(RootCommand.runs==runs,"닫힌 동안 멈춤");
  status.start();runUntil(SystemClock.now+1000);check(RootCommand.runs==runs+1,"열자마자 한 번");
  status.refresh();runUntil(SystemClock.now+1000);check(RootCommand.runs==runs+2,"설정을 바꾸면 한 번");
  // 부팅 직후와 빠르게 닫았다 열기
  open(20000);runUntil(150000);check(RootCommand.runs>=24&&RootCommand.runs<=27,"부팅 직후 5초마다 "+RootCommand.runs);
  for(int i=0;i<20;i++){status.stop();status.start();}
  runUntil(SystemClock.now+10*minute);check(shown.equals("IDLE/idle"),"빠르게 닫았다 열기 "+shown);
  if(problems.isEmpty())System.out.println("status poll cases passed (실제 ApStatus)");
  System.exit(problems.isEmpty()?0:1);
 }
 static class Files{static void write(File f)throws IOException{f.getParentFile().mkdirs();try(FileOutputStream o=new FileOutputStream(f)){o.write("danpungwifi.ApDaemon".getBytes());}}}
}'''}

with tempfile.TemporaryDirectory() as folder:
    temp = Path(folder)
    sources = []
    for name, text in FAKES.items():
        path = temp / 'src' / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding='utf-8')
        sources.append(str(path))
    sources += [str(ROOT / 'app/src' / APP / name) for name in ('ApStatus.java', 'ProbeSchedule.java', 'DongleHint.java', 'PerformanceStats.java')]
    (temp / 'car/net/wlan0').mkdir(parents=True)
    (temp / 'car/net/lo').mkdir()
    (temp / 'car/proc/812').mkdir(parents=True)
    (temp / 'car/proc/812/cmdline').write_text('danpungwifi.ApDaemon')
    classes = temp / 'classes'
    classes.mkdir()
    subprocess.run(['javac', '-nowarn', '-encoding', 'UTF-8', '-cp', SDK, '-d', str(classes), *sources], check=True)
    subprocess.run(['java', '-Dfile.encoding=UTF-8', '-Dstdout.encoding=UTF-8', '-Dstderr.encoding=UTF-8', '-cp', str(classes) + os.pathsep + SDK,
                    'io.github.skystory.quickhomelauncher.StatusPollCheck', str(temp / 'car')], check=True)
