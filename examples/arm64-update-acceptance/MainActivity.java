package org.smartappupdates.acceptance;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.system.Os;
import android.system.OsConstants;
import android.util.Log;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.cundong.utils.PatchUtils;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;

public final class MainActivity extends Activity {
 // App-local fixture logs contain no private state values.
 static final String TAG="SAUAccept";
 static MainActivity visible;
 static Intent pending;
 static final String ACTION="org.smartappupdates.acceptance.INSTALL_STATUS";
 long version;
 TextView details;
 Button update;
 @Override public void onCreate(Bundle saved) {
  super.onCreate(saved);
  LinearLayout layout=new LinearLayout(this);
  layout.setOrientation(LinearLayout.VERTICAL);
  layout.setPadding(32,32,32,32);
  layout.setOnApplyWindowInsetsListener((v, inset)->{
   android.graphics.Insets bars=inset.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
   v.setPadding(bars.left+32,bars.top+32,bars.right+32,bars.bottom+32);
   return inset;
  });
  details=new TextView(this);
  details.setTextSize(18);
  layout.addView(details);
  setContentView(layout);
  try {
   version=getPackageManager().getPackageInfo(getPackageName(),0).getLongVersionCode();
   File marker=new File(getNoBackupFilesDir(),"state.marker");
   if(version==1&&!marker.exists()) try(FileOutputStream out=new FileOutputStream(marker)){
    out.write(UUID.randomUUID().toString().getBytes(StandardCharsets.US_ASCII));out.getFD().sync();
   }
   String msg="SmartAppUpdates acceptance v"+version+"\nPAGE_SIZE="+page()+"\nprocess64="+android.os.Process.is64Bit()+"\nold state="+(marker.exists()?"present":"missing");
   details.setText(msg);
   Log.i(TAG,msg.replace('\n',' '));
   if(version==1){
    update=new Button(this);update.setText("Reconstruct and update");layout.addView(update);
    update.setOnClickListener(v->{
     if(!getPackageManager().canRequestPackageInstalls()){
      startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())));
      return;
     }
     update.setEnabled(false);
     new Thread(()->{
      try{reconstruct();}
      catch(Exception|LinkageError e){Log.e(TAG,"UPDATE_FAILED",e);runOnUiThread(()->{
       details.append("\n"+e);update.setEnabled(true);
      });}
     }).start();
    });
   }
  }catch(Exception e){Log.e(TAG,"START_FAILED",e);details.setText(e.toString());}
 }
 static long page(){return Os.sysconf(OsConstants._SC_PAGESIZE);}
 @Override public void onResume(){super.onResume();visible=this;launch();}
 @Override public void onPause(){if(visible==this)visible=null;super.onPause();}
 static void launch(){
  if(visible!=null&&pending!=null){
   Intent confirmation=pending;pending=null;visible.startActivity(confirmation);
   Log.i(TAG,"SYSTEM_CONFIRMATION_OPENED");
  }
 }
 static void copy(InputStream in,OutputStream out)throws IOException{
  byte[] b=new byte[16384];
  for(int n;(n=in.read(b))!=-1;)out.write(b,0,n);
 }
 static String read(File f)throws IOException{
  try(FileInputStream in=new FileInputStream(f)){ByteArrayOutputStream out=new ByteArrayOutputStream();copy(in,out);return new String(out.toByteArray(),StandardCharsets.US_ASCII).trim();}
 }
 static String sha(File f)throws Exception{
  MessageDigest d=MessageDigest.getInstance("SHA-256");
  try(FileInputStream in=new FileInputStream(f)){byte[] b=new byte[16384];for(int n;(n=in.read(b))!=-1;)d.update(b,0,n);}
  StringBuilder s=new StringBuilder();for(byte b:d.digest())s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();
 }
 void reconstruct()throws Exception{
  if(page()!=16384||!android.os.Process.is64Bit()||!"arm64-v8a".equals(Build.SUPPORTED_ABIS[0]))throw new IllegalStateException("Expected ARM64 16 KB");
  File old=new File(getApplicationInfo().sourceDir),dir=getFilesDir(),out=new File(dir,"reconstructed.apk");
  String oldHash=sha(old);
  if(!oldHash.equals(read(new File(dir,"old.sha"))))throw new SecurityException("Unexpected installed old APK");
  int result=PatchUtils.patch(old.getPath(),out.getPath(),new File(dir,"update.patch").getPath());
  if(result!=PatchUtils.SUCCESS)throw new IOException("patch="+result);
  String newHash=sha(out);
  if(!newHash.equals(read(new File(dir,"new.sha"))))throw new SecurityException("Wrong rebuilt APK hash");
  PackageManager pm=getPackageManager();
  PackageInfo installed=pm.getPackageInfo(getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES);
  PackageInfo target=pm.getPackageArchiveInfo(out.getPath(),PackageManager.GET_SIGNING_CERTIFICATES);
  if(target==null||!getPackageName().equals(target.packageName)||target.getLongVersionCode()!=2||installed.signingInfo==null||target.signingInfo==null||
   !Arrays.equals(installed.signingInfo.getApkContentsSigners(),target.signingInfo.getApkContentsSigners()))throw new SecurityException("Bad package, version or signer");
  Log.i(TAG,"RECONSTRUCTION_VERIFIED old="+oldHash+" new="+newHash);
  PackageInstaller installer=pm.getPackageInstaller();
  PackageInstaller.SessionParams params=new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
  params.setAppPackageName(getPackageName());params.setSize(out.length());params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
  int id=installer.createSession(params);
  try(PackageInstaller.Session session=installer.openSession(id)){
   try(FileInputStream in=new FileInputStream(out);OutputStream apk=session.openWrite("base.apk",0,out.length())){copy(in,apk);session.fsync(apk);}
   PendingIntent callback=PendingIntent.getBroadcast(this,id,new Intent(this,InstallStatus.class).setAction(ACTION),PendingIntent.FLAG_MUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
   session.commit(callback.getIntentSender());
  }catch(Exception e){installer.abandonSession(id);throw e;}
 }
 public static final class InstallStatus extends BroadcastReceiver{
  @Override public void onReceive(Context ctx,Intent intent){
   if(!ACTION.equals(intent.getAction()))return;
   int status=intent.getIntExtra(PackageInstaller.EXTRA_STATUS,PackageInstaller.STATUS_FAILURE);
   Log.i(TAG,"INSTALL_STATUS="+status+" "+intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
   if(status==PackageInstaller.STATUS_PENDING_USER_ACTION){pending=intent.getParcelableExtra(Intent.EXTRA_INTENT,Intent.class);launch();}
   else if(status!=PackageInstaller.STATUS_SUCCESS&&visible!=null&&visible.update!=null){visible.details.append("\nInstallation status "+status);visible.update.setEnabled(true);}
  }
 }
}
