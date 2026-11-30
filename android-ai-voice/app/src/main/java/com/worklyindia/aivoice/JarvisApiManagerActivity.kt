package com.worklyindia.aivoice

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast

/** Manage cloud API credentials and optional on-device Qwen selection. */
class JarvisApiManagerActivity:Activity(){
 private val ink get()=ChatWorkTheme.color(this,0xFF142033.toInt())
 private val muted get()=ChatWorkTheme.color(this,0xFF65748B.toInt())
 private val bg get()=ChatWorkTheme.color(this,0xFFF4F7FB.toInt())
 private val surface get()=ChatWorkTheme.color(this,0xFFFFFFFF.toInt())
 private lateinit var list:LinearLayout
 private var cloudReady=false
 private fun dp(v:Int)=(v*resources.displayMetrics.density).toInt()
 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);ChatWorkTheme.applyWindow(this);render()}
 private fun render(){
  val root=LinearLayout(this).apply{orientation=1;setBackgroundColor(bg)}
  val header=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL;setPadding(dp(12),dp(8),dp(16),dp(8))}
  header.addView(TextView(this).apply{text="‹";textSize=34f;gravity=Gravity.CENTER;setTextColor(ink);setOnClickListener{finish()}},LinearLayout.LayoutParams(dp(48),dp(48)))
  header.addView(TextView(this).apply{text="AI API Manager";textSize=20f;setTextColor(ink);typeface=android.graphics.Typeface.DEFAULT_BOLD})
  root.addView(header)
  val scroll=ScrollView(this);val content=LinearLayout(this).apply{orientation=1;setPadding(dp(16),dp(8),dp(16),dp(24))}
  scroll.addView(content);root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
  content.addView(TextView(this).apply{text="AI platforms & fallback";textSize=18f;setTextColor(ink);typeface=android.graphics.Typeface.DEFAULT_BOLD})
  content.addView(TextView(this).apply{text="Cloud APIs are tried in priority order. You can also choose a downloaded Qwen model to run JARVIS directly on this phone without an API key, Cloudflare, or internet access.";textSize=13f;setTextColor(muted);setPadding(0,dp(6),0,dp(14))})
  content.addView(Button(this).apply{text="＋  Add API / Select local model";isAllCaps=false;setOnClickListener{showAddDialog()}},LinearLayout.LayoutParams(-1,-2))
  list=LinearLayout(this).apply{orientation=1};content.addView(list,LinearLayout.LayoutParams(-1,-2))
  refreshList();setContentView(root)
  Thread { runCatching { JarvisApiCloudSync.syncFromCloud(this) }.onSuccess { cloudReady=true;runOnUiThread { refreshList() } }.onFailure { error -> cloudReady=false;runOnUiThread { Toast.makeText(this,error.message ?: "Could not restore saved APIs.",Toast.LENGTH_LONG).show();refreshList() } } }.start()
 }
 private fun refreshList(){
  list.removeAllViews()
  val localId=JarvisSettingsStore.selectedLocalQwenModel(this)
  if(localId!=null){
   val manager=QwenModelManager(this);val model=manager.models.firstOrNull{it.id==localId}
   val usable=model!=null && manager.valid(manager.file(model),model)
   list.addView(TextView(this).apply{text="LOCAL MODEL · "+(model?.title ?: localId)+"\n"+(if(usable)"Selected for JARVIS · No API required" else "Selected model file missing · Re-download it");textSize=14f;setTextColor(ink);setPadding(dp(12),dp(14),dp(12),dp(14));setBackgroundColor(surface)})
   list.addView(Button(this).apply{text="Remove local model selection";isAllCaps=false;setOnClickListener{JarvisSettingsStore.setSelectedLocalQwenModel(this@JarvisApiManagerActivity,null);refreshList()}},LinearLayout.LayoutParams(-1,-2))
  }
  val items=JarvisApiStore.entries(this)
  if(items.isEmpty())list.addView(TextView(this).apply{text="No cloud API saved. A local Qwen model can work without one.";textSize=14f;setTextColor(muted);setPadding(0,dp(18),0,dp(18))})
  items.forEachIndexed{index,item->
   val card=LinearLayout(this).apply{orientation=1;setPadding(dp(14),dp(12),dp(14),dp(12));setBackgroundColor(surface)}
   card.addView(TextView(this).apply{text=(index+1).toString()+". "+item.provider.label;textSize=16f;setTextColor(ink);typeface=android.graphics.Typeface.DEFAULT_BOLD})
   card.addView(TextView(this).apply{text="Model: "+item.model+"\nAPI key: ••••••••••••";textSize=12f;setTextColor(muted);setPadding(0,dp(5),0,dp(8))})
   val actions=LinearLayout(this).apply{gravity=Gravity.END}
   fun action(label:String,run:()->Unit){actions.addView(Button(this@JarvisApiManagerActivity).apply{text=label;isAllCaps=false;minWidth=dp(44);setOnClickListener{run()}})}
   action("↑"){if(cloudReady){val ordered=items.toMutableList();val to=index-1;if(to>=0){val v=ordered.removeAt(index);ordered.add(to,v);runCloudOrder(ordered)}}}
   action("↓"){if(cloudReady){val ordered=items.toMutableList();val to=index+1;if(to<ordered.size){val v=ordered.removeAt(index);ordered.add(to,v);runCloudOrder(ordered)}}}
   action("Edit"){showAddDialog(item.provider.id,item.model,item.endpoint)}
   action("Delete"){AlertDialog.Builder(this).setTitle("Remove "+item.provider.label+"?").setMessage("This API will be removed from the fallback order.").setNegativeButton("Cancel",null).setPositiveButton("Remove"){_,_->Thread { runCatching { JarvisApiCloudSync.delete(this,item.id) }.onSuccess { runOnUiThread { refreshList();Toast.makeText(this,"API removed from your account.",Toast.LENGTH_SHORT).show() } }.onFailure { e -> runOnUiThread { Toast.makeText(this,e.message ?: "Delete failed.",Toast.LENGTH_LONG).show() } } }.start()}.show()}
   card.addView(actions);val lp=LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(10);list.addView(card,lp)
  }
 }
 private fun showAddDialog(existingId:String?=null,modelValue:String?=null,endpointValue:String?=null){
  val providers=JarvisApiStore.catalog
  val localLabel="On-device Qwen · No API / No Cloudflare"
  val labels=providers.map{it.label}+localLabel
  val box=LinearLayout(this).apply{orientation=1;setPadding(dp(20),dp(8),dp(20),0)}
  val provider=Spinner(this).apply{
   adapter=ArrayAdapter(this@JarvisApiManagerActivity,android.R.layout.simple_spinner_dropdown_item,labels)
   val localSelected=existingId==null && JarvisSettingsStore.selectedLocalQwenModel(this@JarvisApiManagerActivity)!=null
   setSelection(if(localSelected)providers.size else providers.indexOfFirst{it.id==existingId}.coerceAtLeast(0))
   isEnabled=existingId==null
  }
  val model=EditText(this).apply{hint="Model ID";setSingleLine(true);setTextColor(ink);setHintTextColor(muted)}
  val endpoint=EditText(this).apply{hint="API endpoint (HTTPS)";setSingleLine(true);setTextColor(ink);setHintTextColor(muted)}
  val key=EditText(this).apply{hint=if(existingId==null)"API key" else "New API key (leave blank to keep saved key)";setSingleLine(true);inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD;setTextColor(ink);setHintTextColor(muted)}
  val eye=Button(this).apply{text="Show API key";isAllCaps=false;setOnClickListener{val visible=key.inputType==(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD);key.inputType=if(visible)InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD;text=if(visible)"Hide API key" else "Show API key";key.setSelection(key.text.length)}}
  val localHint=TextView(this).apply{textSize=12f;setTextColor(muted);setPadding(0,dp(6),0,dp(6))}
  val localModel=Spinner(this)
  val localDownload=Button(this).apply{text="Open Download Models";isAllCaps=false;setOnClickListener{startActivity(Intent(this@JarvisApiManagerActivity,SpeechDownloadsActivity::class.java))}}
  box.addView(TextView(this).apply{text="Platform";setTextColor(ink)});box.addView(provider)
  box.addView(model);box.addView(endpoint);box.addView(key);box.addView(eye)
  box.addView(localHint);box.addView(localModel);box.addView(localDownload)
  val qwenManager=QwenModelManager(this)
  val downloaded=qwenManager.models.filter{m->val state=qwenManager.snapshot(m).state;state==QwenModelManager.State.READY||state==QwenModelManager.State.NEEDS_TEST}
  localModel.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,downloaded.map{m->m.title+" · "+(if(qwenManager.snapshot(m).state==QwenModelManager.State.NEEDS_TEST)"Downloaded · Test optional" else "Downloaded · Ready")})
  val savedLocal=JarvisSettingsStore.selectedLocalQwenModel(this)
  val savedIndex=downloaded.indexOfFirst{it.id==savedLocal}
  if(savedIndex>=0)localModel.setSelection(savedIndex)
  fun showMode(){
   val isLocal=provider.selectedItemPosition==providers.size
   listOf(model,endpoint,key,eye).forEach{it.visibility=if(isLocal)View.GONE else View.VISIBLE}
   localHint.visibility=if(isLocal)View.VISIBLE else View.GONE
   localModel.visibility=if(isLocal)View.VISIBLE else View.GONE
   localDownload.visibility=if(isLocal)View.VISIBLE else View.GONE
   localHint.text=if(downloaded.isEmpty())"No downloaded Qwen model found. Download one first. Test Model is optional; downloaded model files can be selected directly." else "Choose a Qwen model already downloaded on this phone. Test Model is optional and no API key or Cloudflare service is used."
  }
  fun updateDefaults(){val p=providers[provider.selectedItemPosition.coerceIn(0,providers.lastIndex)];if(model.text.isNullOrBlank()||modelValue==null)model.setText(p.model);if(endpoint.text.isNullOrBlank()||endpointValue==null)endpoint.setText(p.endpoint)}
  provider.onItemSelectedListener=object:android.widget.AdapterView.OnItemSelectedListener{
   override fun onNothingSelected(parent:android.widget.AdapterView<*>?){}
   override fun onItemSelected(parent:android.widget.AdapterView<*>?,view:View?,position:Int,id:Long){if(position<providers.size&&existingId==null)updateDefaults();showMode()}
  }
  val initial=providers.firstOrNull{it.id==existingId}?:providers.first()
  model.setText(modelValue?:initial.model);endpoint.setText(endpointValue?:initial.endpoint)
  showMode()
  val dialog=AlertDialog.Builder(this).setTitle(if(existingId==null)"Add API / Select local AI" else "Edit AI API").setView(box).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create()
  dialog.setOnShowListener{dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
   if(provider.selectedItemPosition==providers.size){
    val chosen=downloaded.getOrNull(localModel.selectedItemPosition)
    if(chosen==null){Toast.makeText(this,"Download a Qwen model first. Test Model is not required.",Toast.LENGTH_LONG).show();return@setOnClickListener}
    JarvisSettingsStore.setSelectedLocalQwenModel(this,chosen.id)
    dialog.dismiss();refreshList()
    Toast.makeText(this,chosen.title+" selected for local JARVIS. No API key needed.",Toast.LENGTH_LONG).show()
    return@setOnClickListener
   }
   val p=providers[provider.selectedItemPosition];val secret=key.text?.toString().orEmpty()
   if(!cloudReady){Toast.makeText(this,"Wait until your saved APIs finish restoring.",Toast.LENGTH_SHORT).show();return@setOnClickListener}
   dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled=false
   Thread { runCatching {
    JarvisApiCloudSync.save(this,p.id,model.text.toString(),endpoint.text.toString(),secret,run { val current=JarvisApiStore.entries(this);val index=current.indexOfFirst{it.provider.id==p.id};if(index>=0)index+1 else current.size+1 })
   }.onSuccess {
    JarvisSettingsStore.setSelectedLocalQwenModel(this,null)
    runOnUiThread{dialog.dismiss();refreshList();Toast.makeText(this,p.label+" securely saved to your Workly account.",Toast.LENGTH_SHORT).show()}
   }.onFailure{e->runOnUiThread{dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled=true;Toast.makeText(this,e.message?:"Could not save API.",Toast.LENGTH_LONG).show()}}
   }.start()
  }}
  dialog.show()
 }
 private fun runCloudOrder(items:List<JarvisApiStore.Entry>){
  Thread { runCatching{JarvisApiCloudSync.reorder(this,items)}.onSuccess{runOnUiThread{refreshList()}}.onFailure{e->runCatching{JarvisApiCloudSync.syncFromCloud(this)};runOnUiThread{refreshList();Toast.makeText(this,e.message?:"Could not update fallback priority.",Toast.LENGTH_LONG).show()}} }.start()
 }
}