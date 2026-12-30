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
import android.os.SystemClock;
import java.util.concurrent.atomic.AtomicBoolean;

@RunWith(AndroidJUnit4.class)
public class SmokeTest {
 private View find(View v,String text){
  if(v instanceof TextView&&text.equals(((TextView)v).getText().toString()))return v;
  if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){View x=find(g.getChildAt(i),text);if(x!=null)return x;}}
  return null;
 }
 private boolean contains(View v,String text){
  if(v instanceof TextView&&((TextView)v).getText().toString().contains(text))return true;
  if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)if(contains(g.getChildAt(i),text))return true;}
  return false;
 }
 private void click(android.app.Activity a,String text){
  View v=find(a.getWindow().getDecorView(),text);assertNotNull(text,v);assertTrue(v.performClick());
 }
 private void awaitText(ActivityScenario<MainActivity> s,String value){
  long deadline=SystemClock.elapsedRealtime()+15000;
  AtomicBoolean found=new AtomicBoolean(false);
  do{
   s.onActivity(a->found.set(contains(a.getWindow().getDecorView(),value)));
   if(found.get())return;
   SystemClock.sleep(250);
  }while(SystemClock.elapsedRealtime()<deadline);
  fail("Missing after waiting: "+value);
 }
 @Test public void launchAndNavigate(){
  InstrumentationRegistry.getInstrumentation().getTargetContext().getSharedPreferences("smarttrader_v4_fixture",0).edit().clear().putBoolean("scanEnabled",false).commit();
  Intent i=new Intent(InstrumentationRegistry.getInstrumentation().getTargetContext(),MainActivity.class);
  i.putExtra("smoke_fixture",true);
  try(ActivityScenario<MainActivity> s=ActivityScenario.launch(i)){
   awaitText(s,"تحليل حديث 2 / 6");
   s.onActivity(a->{assertNotNull(find(a.getWindow().getDecorView(),"استئناف المسح"));click(a,"استئناف المسح");});
   awaitText(s,"تحليل حديث 6 / 6");
   s.onActivity(a->{click(a,"مركز المحرك والمخاطر");assertTrue(contains(a.getWindow().getDecorView(),"حماية المحفظة"));assertTrue(contains(a.getWindow().getDecorView(),"الخسائر المغلقة اليوم"));assertTrue(contains(a.getWindow().getDecorView(),"طلبات أولوية"));click(a,"2%");assertTrue(contains(a.getWindow().getDecorView(),"20.00 USDT (2%)"));click(a,"الرئيسية");});
   s.onActivity(a->{assertTrue(contains(a.getWindow().getDecorView(),"أثر تقييم المراكز"));click(a,"إيقاف المسح مؤقتاً");assertNotNull(find(a.getWindow().getDecorView(),"استئناف المسح"));click(a,"استئناف المسح");});
   s.onActivity(a->{assertNotNull(find(a.getWindow().getDecorView(),"اختبار • بيانات اصطناعية"));click(a,"نبض السوق");assertNotNull(find(a.getWindow().getDecorView(),"Spot • 15 دقيقة"));assertNotNull(find(a.getWindow().getDecorView(),"Futures 1x • 15 دقيقة"));click(a,"الأسواق");click(a,"التحليل");assertNotNull(find(a.getWindow().getDecorView(),"نتيجة التحليل الفني"));click(a,"5m");assertNotNull(find(a.getWindow().getDecorView(),"5m"));click(a,"15m");assertNotNull(find(a.getWindow().getDecorView(),"شراء Spot ورقي"));click(a,"شراء Spot ورقي");assertNotNull(find(a.getWindow().getDecorView(),"تم فتح صفقة ورقية"));click(a,"الصفقات");assertNotNull(find(a.getWindow().getDecorView(),"الصفقات المفتوحة (1)"));assertTrue(contains(a.getWindow().getDecorView(),"الوقف والهدف تحت المراقبة"));assertNotNull(find(a.getWindow().getDecorView(),"حفظ سجل الصفقات CSV"));click(a,"إغلاق ورقي");assertNotNull(find(a.getWindow().getDecorView(),"السجل (1)"));click(a,"الإعدادات");assertNotNull(find(a.getWindow().getDecorView(),"إعادة الاتصال"));click(a,"الرئيسية");});
   s.recreate();s.onActivity(a->{click(a,"سجل القرارات");assertTrue(contains(a.getWindow().getDecorView(),"فتح يدوي ورقي"));assertTrue(contains(a.getWindow().getDecorView(),"إغلاق يدوي ورقي"));click(a,"الصفقات");assertNotNull(find(a.getWindow().getDecorView(),"السجل (1)"));click(a,"المختبر");assertTrue(contains(a.getWindow().getDecorView(),"مختبر الاستراتيجيات"));click(a,"بدء الاختبار التاريخي");});
   awaitText(s,"اكتمل الاختبار التاريخي");
   s.onActivity(a->{assertTrue(contains(a.getWindow().getDecorView(),"تقرير الأداء التاريخي"));assertTrue(contains(a.getWindow().getDecorView(),"بيانات اختبار اصطناعية"));assertTrue(contains(a.getWindow().getDecorView(),"اختبار الثبات عبر الزمن"));assertTrue(contains(a.getWindow().getDecorView(),"اختراق نطاق 20 شمعة"));assertTrue(contains(a.getWindow().getDecorView(),"فرق المطابقة"));assertNotNull(find(a.getWindow().getDecorView(),"حفظ التقرير CSV"));click(a,"الصفقات");assertNotNull(find(a.getWindow().getDecorView(),"السجل (1)"));click(a,"المختبر");assertTrue(contains(a.getWindow().getDecorView(),"تقرير الأداء التاريخي"));});
  }
 }
}
