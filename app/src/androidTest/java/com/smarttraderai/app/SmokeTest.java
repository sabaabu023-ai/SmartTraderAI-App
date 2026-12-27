package com.smarttraderai.app;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class SmokeTest {
 private View find(View v,String text){
  if(v instanceof TextView&&text.equals(((TextView)v).getText().toString()))return v;
  if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){View x=find(g.getChildAt(i),text);if(x!=null)return x;}}
  return null;
 }
 private void click(android.app.Activity a,String text){
  View v=find(a.getWindow().getDecorView(),text);assertNotNull(text,v);assertTrue(v.performClick());
 }
 @Test public void launchAndNavigate(){
  Intent i=new Intent(InstrumentationRegistry.getInstrumentation().getTargetContext(),MainActivity.class);
  i.putExtra("smoke_fixture",true);
  try(ActivityScenario<MainActivity> s=ActivityScenario.launch(i)){
   s.onActivity(a->{assertNotNull(find(a.getWindow().getDecorView(),"اختبار • بيانات اصطناعية"));click(a,"الأسواق");click(a,"التداول");assertNotNull(find(a.getWindow().getDecorView(),"شراء Spot ورقي"));click(a,"الصفقات");click(a,"الإعدادات");assertNotNull(find(a.getWindow().getDecorView(),"إعادة الاتصال"));click(a,"الرئيسية");});
  }
 }
}
