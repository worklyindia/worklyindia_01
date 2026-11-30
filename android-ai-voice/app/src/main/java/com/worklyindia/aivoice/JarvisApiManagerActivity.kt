package com.worklyindia.aivoice
import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast

/** Manage API credentials and their ordered fallback priority. */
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
  content.addView(TextView(this).apply{text="Fallback order";textSize=18f;setTextColor(ink);typeface=android.graphics.Typeface.DEFAULT_BOLD})
  content.addView(TextView(this).apply{text="Priority 1 is tried first. If it fails, JARVIS moves to 2, then 3. APIs are encrypted and synced to your Workly account, so they restore after reinstall.";textSize=13f;setTextColor(muted);setPadding(0,dp(6),0,dp(14))})
  content.addView(Button(this).apply{text="＋  Add API";isAllCaps=false;setOnClickListener{showAddDialog()}},LinearLayout.LayoutParams(-1,-2))
  list=LinearLayout(this).apply{orientation=1};content.addView(list,LinearLayout.LayoutParams(-1,-2))
  refreshList();setContentView(root)
  Thread { runCatching { JarvisApiCloudSync.syncFromCloud(this) }.onSuccess { cloudReady=true;runOnUiThread { refreshList() } }.onFailure { error -> runOnUiThread { Toast.makeText(this,error.message ?: "Could not restore saved APIs.",Toast.LENGTH_LONG).show() } } }.start()
 }
 private fun refreshList(){
  list.removeAllViews();val items=JarvisApiStore.entries(this)
  if(items.isEmpty())list.addView(TextView(this).apply{text="No API saved yet. Tap Add API to connect your first provider.";textSize=14f;setTextColor(muted);setPadding(0,dp(18),0,dp(18))})
  items.forEachIndexed{index,item->
   val card=LinearLayout(this).apply{orientation=1;setPadding(dp(14),dp(12),dp(14),dp(12));setBackgroundColor(surface)}
   card.addView(TextView(this).apply{text="\${index+1}. \${item.provider.label}";textSize=16f;setTextColor(ink);typeface=android.graphics.Typeface.DEFAULT_BOLD})
   card.addView(TextView(this).apply{text="Model: \${item.model}\\nAPI key: ••••••••••••";textSize=12f;setTextColor(muted);setPadding(0,dp(5),0,dp(8))})
   val actions=LinearLayout(this).apply{gravity=Gravity.END}
   fun action(label:String,run:()->Unit){actions.addView(Button(this@JarvisApiManagerActivity).apply{text=label;isAllCaps=false;minWidth=dp(44);setOnClickListener{run()}})}
   action("↑"){if(!cloudReady)return@action;val ordered=items.toMutableList();val to=index-1;if(to>=0){val v=ordered.removeAt(index);ordered.add(to,v);runCloudOrder(ordered)}}
   action("↓"){if(!cloudReady)return@action;val ordered=items.toMutableList();val to=index+1;if(to<ordered.size){val v=ordered.removeAt(index);ordered.add(to,v);runCloudOrder(ordered)}}
   action("Edit"){showAddDialog(item.provider.id,item.model,item.endpoint)}
   action("Delete"){AlertDialog.Builder(this).setTitle("Remove \${item.provider.label}?").setMessage("This API will be removed from the fallback order.").setNegativeButton("Cancel",null).setPositiveButton("Remove"){_,_->Thread { runCatching { JarvisApiCloudSync.delete(this,item.id) }.onSuccess { runOnUiThread { refreshList();Toast.makeText(this,"API removed from your account.",Toast.LENGTH_SHORT).show() } }.onFailure { e -> runOnUiThread { Toast.makeText(this,e.message ?: "Delete failed.",Toast.LENGTH_LONG).show() } } }.start()}.show()}
   card.addView(actions);val lp=LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(10);list.addView(card,lp)
  }
 }
 private fun showAddDialog(existingId:String?=null,modelValue:String?=null,endpointValue:String?=null){
  val providers=JarvisApiStore.catalog
  val box=LinearLayout(this).apply{orientation=1;setPadding(dp(20),dp(8),dp(20),0)}
  val provider=Spinner(this).apply{adapter=ArrayAdapter(this@JarvisApiManagerActivity,android.R.layout.simple_spinner_dropdown_item,providers.map{it.label});setSelection(providers.indexOfFirst{it.id==existingId}.coerceAtLeast(0));isEnabled=existingId==null}
  val model=EditText(this).apply{hint="Model ID";setSingleLine(true);setTextColor(ink);setHintTextColor(muted)}
  val endpoint=EditText(this).apply{hint="API endpoint (HTTPS)";setSingleLine(true);setTextColor(ink);setHintTextColor(muted)}
  val key=EditText(this).apply{hint=if(existingId==null)"API key" else "New API key (leave blank to keep saved key)";setSingleLine(true);inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD;setTextColor(ink);setHintTextColor(muted)}
  val eye=Button(this).apply{text="Show API key";isAllCaps=false;setOnClickListener{val visible=key.inputType==(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD);key.inputType=if(visible)InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD;text=if(visible)"Hide API key" else "Show API key";key.setSelection(key.text.length)}}
  box.addView(TextView(this).apply{text="Platform";setTextColor(ink)});box.addView(provider);box.addView(model);box.addView(endpoint);box.addView(key);box.addView(eye)
  fun updateDefaults(){val p=providers[provider.selectedItemPosition];if(model.text.isNullOrBlank()||modelValue==null)model.setText(p.model);if(endpoint.text.isNullOrBlank()||endpointValue==null)endpoint.setText(p.endpoint)}
  provider.onItemSelectedListener=object:android.widget.AdapterView.OnItemSelectedListener{
   override fun onNothingSelected(parent:android.widget.AdapterView<*>?){}
   override fun onItemSelected(parent:android.widget.AdapterView<*>?,view:android.view.View?,position:Int,id:Long){if(existingId==null)updateDefaults()}
  }
  val initial=providers.firstOrNull{it.id==existingId} ?: providers.first()
  model.setText(modelValue?:initial.model);endpoint.setText(endpointValue?:initial.endpoint)
  val dialog=AlertDialog.Builder(this).setTitle(if(existingId==null)"Add AI API" else "Edit AI API").setView(box).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create()
  dialog.setOnShowListener{dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
   val p=providers[provider.selectedItemPosition];val secret=key.text?.toString().orEmpty()
   if(!cloudReady){Toast.makeText(this,"Wait until your saved APIs finish restoring.",Toast.LENGTH_SHORT).show();return@setOnClickListener}
   dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled=false
   Thread { runCatching { JarvisApiCloudSync.save(this,p.id,model.text.toString(),endpoint.text.toString(),secret,run { val current=JarvisApiStore.entries(this); val index=current.indexOfFirst { it.provider.id==p.id }; if(index>=0) index+1 else current.size+1 }) }
    .onSuccess { runOnUiThread { dialog.dismiss();refreshList();Toast.makeText(this,p.label+" securely saved to your Workly account.",Toast.LENGTH_SHORT).show() } }
    .onFailure { e -> runOnUiThread { dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled=true;Toast.makeText(this,e.message ?: "Could not save API.",Toast.LENGTH_LONG).show() } }
   }.start()
  }}
  dialog.show()
 }
 private fun runCloudOrder(items:List<JarvisApiStore.Entry>){
  Thread { runCatching { JarvisApiCloudSync.reorder(this,items) }.onSuccess { runOnUiThread { refreshList() } }.onFailure { e -> runCatching { JarvisApiCloudSync.syncFromCloud(this) };runOnUiThread { refreshList();Toast.makeText(this,e.message ?: "Could not update fallback priority.",Toast.LENGTH_LONG).show() } } }.start()
 }
}
