package com.worklyindia.aivoice

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Ordered, encrypted JARVIS AI provider credentials. */
object JarvisApiStore {
 data class Provider(val id:String,val label:String,val endpoint:String,val model:String,val format:String="openai")
 data class Entry(val id:String,val provider:Provider,val apiKey:String,val model:String,val endpoint:String)
 val catalog=listOf(
  Provider("openai","OpenAI","https://api.openai.com/v1/chat/completions","gpt-4o-mini"),
  Provider("gemini","Google Gemini","https://generativelanguage.googleapis.com/v1beta/models","gemini-2.5-flash","gemini"),
  Provider("anthropic","Anthropic Claude","https://api.anthropic.com/v1/messages","claude-sonnet-4-5","anthropic"),
  Provider("groq","Groq","https://api.groq.com/openai/v1/chat/completions","openai/gpt-oss-20b"),
  Provider("openrouter","OpenRouter","https://openrouter.ai/api/v1/chat/completions","openai/gpt-4o-mini"),
  Provider("vercel","Vercel AI Gateway","https://ai-gateway.vercel.sh/v1/chat/completions","openai/gpt-4o-mini"),
  Provider("deepseek","DeepSeek","https://api.deepseek.com/chat/completions","deepseek-chat"),
  Provider("mistral","Mistral AI","https://api.mistral.ai/v1/chat/completions","mistral-small-latest"),
  Provider("xai","xAI Grok","https://api.x.ai/v1/chat/completions","grok-3-mini"),
  Provider("together","Together AI","https://api.together.xyz/v1/chat/completions","meta-llama/Llama-3.3-70B-Instruct-Turbo"),
  Provider("fireworks","Fireworks AI","https://api.fireworks.ai/inference/v1/chat/completions","accounts/fireworks/models/llama-v3p3-70b-instruct"),
  Provider("cerebras","Cerebras","https://api.cerebras.ai/v1/chat/completions","llama-3.3-70b"),
  Provider("sambanova","SambaNova","https://api.sambanova.ai/v1/chat/completions","Meta-Llama-3.3-70B-Instruct"),
  Provider("perplexity","Perplexity","https://api.perplexity.ai/chat/completions","sonar"),
  Provider("cohere","Cohere","https://api.cohere.com/compatibility/v1/chat/completions","command-r7b-12-2024"),
  Provider("custom","Custom OpenAI-compatible","https://example.com/v1/chat/completions","model-name")
 )
 private const val PREF="chatwork_jarvis_api_manager"
 private const val ALIAS="chatwork_jarvis_api_manager_v1"
 private fun prefs(c:Context)=c.getSharedPreferences(PREF,Context.MODE_PRIVATE)
 // Learn real response latency per provider on this device. Unknown providers keep
 // their configured order until they have completed one successful request.
 private fun latencyMs(c:Context,providerId:String):Long =
  prefs(c).getLong("latency_"+providerId,-1L)
 private fun rememberLatency(c:Context,providerId:String,elapsedMs:Long) {
  prefs(c).edit().putLong("latency_"+providerId,elapsedMs.coerceAtLeast(1L)).apply()
 }
 fun lastUsedProvider(c:Context):String? = prefs(c).getString("last_used_provider",null)
 fun lastUsedModel(c:Context):String? = prefs(c).getString("last_used_model",null)
 fun clearLastUsed(c:Context) {
  prefs(c).edit().remove("last_used_provider").remove("last_used_model").apply()
 }
 private fun rememberLastUsed(c:Context,providerId:String,model:String) {
  prefs(c).edit().putString("last_used_provider",providerId).putString("last_used_model",model).apply()
 }
 fun entries(c:Context):List<Entry> = runCatching {
  val a=JSONArray(prefs(c).getString("entries","[]") ?: "[]")
  val loaded=(0 until a.length()).mapNotNull { i ->
   val o=a.optJSONObject(i) ?: return@mapNotNull null
   val p=catalog.firstOrNull{it.id==o.optString("provider")} ?: return@mapNotNull null
   val secret=o.optString("key")
   val key=runCatching{decrypt(secret)}.getOrNull().orEmpty()
   if(key.isBlank()) null else Entry(o.optString("id"),p,key,o.optString("model",p.model),o.optString("endpoint",p.endpoint))
  }
  if(loaded.isNotEmpty()) loaded else if(prefs(c).getBoolean("legacy_migrated",false)) emptyList() else {
   val legacy=JarvisSettingsStore.read(c)
   val provider=catalog.firstOrNull{it.id==legacy.provider}
   val migrated=if(provider!=null && legacy.apiKey.isNotBlank()) listOf(Entry("legacy_"+provider.id,provider,legacy.apiKey,provider.model,provider.endpoint)) else emptyList()
   write(c,migrated);migrated
  }
 }.getOrDefault(emptyList())
 private fun hasValidatedInternet(c:Context):Boolean {
  val manager=c.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
  val network=manager.activeNetwork ?: return false
  val caps=manager.getNetworkCapabilities(network) ?: return false
  return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
   caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
 }
 fun localPriority(c:Context, apiCount:Int):Int {
  return prefs(c).getInt("local_fallback_priority",apiCount).coerceIn(0,apiCount)
 }
 fun setLocalPriority(c:Context, priority:Int) {
  check(prefs(c).edit().putInt("local_fallback_priority",priority.coerceAtLeast(0)).commit()) { "Could not save local fallback priority." }
 }
 fun generateReply(c:Context,prompt:String,localModelId:String?=null):String {
  val savedProviders=entries(c)
  check(savedProviders.isNotEmpty() || localModelId!=null){"Add an AI API or select a downloaded local Qwen model in JARVIS AI API Manager."}
  // Route by task complexity using only models the user has actually configured.
  // Prefer fast model tiers, then providers that have actually responded fastest on this phone.
  // The saved user order remains the tie-breaker for providers with no latency history.
  val complexityText=prompt.lowercase(java.util.Locale.ROOT)
  val complexTask=Regex("\\b(analy[sz]e|architecture|debug|diagnos|research|compare|multi.?step|plan|reason|strategy|implement|refactor|security|database|migration|long.?term|complex|detailed|review|audit|કોડ|વિશ્લેષણ|योजना|विश्लेषण|जटिल|रिसर्च)\\b").containsMatchIn(complexityText) ||
   complexityText.length>1800
  fun modelTier(entry:Entry):Int {
   val name=(entry.model+" "+entry.provider.id).lowercase(java.util.Locale.ROOT)
   val strong=Regex("(reason|reasoner|thinking|opus|sonnet|pro|r1|70b|72b|32b|27b|large|max)").containsMatchIn(name)
   val fast=Regex("(flash|mini|haiku|8b|small|fast|instant|0\\.5b|0\\.6b|1\\.5b|3b)").containsMatchIn(name)
   return when { complexTask && strong->0; !complexTask && fast->0; complexTask && fast->2; !complexTask && strong->2; else->1 }
  }
  val providers=savedProviders.withIndex().sortedWith(
   compareBy<IndexedValue<Entry>>({modelTier(it.value)})
    .thenBy { latencyMs(c,it.value.provider.id).let { ms -> if(ms<0L) Long.MAX_VALUE else ms } }
    .thenBy { it.index }
  ).map{it.value}
  val maxTokens=if(complexTask)1400 else 480
  // Short requests should not wait nearly a minute on a slow/unreachable provider
  // before falling back. Complex work gets a larger generation window.
  val readTimeoutMs=if(complexTask)40000 else 14000
  val system="You are JARVIS, an Android-first mobile AI companion. Select an answer strategy suited to the task. For simple commands, answer directly and briefly. For complex work, reason carefully, structure the steps, check assumptions, and state blockers. Never claim an action succeeded unless its tool result confirms it. Write clean spoken sentences without Markdown."
  val failures=mutableListOf<String>()
  fun tryLocal():String {
   val manager=QwenModelManager(c)
   val model=manager.models.firstOrNull{it.id==localModelId} ?: error("Selected local Qwen model is not in the model catalog.")
   val file=manager.file(model)
   check(manager.valid(file,model)){"${model.title} is missing or incomplete. Open Download Models and download it again."}
   val engine=OfflineAiEngine()
   try {
    check(engine.loadModel(file)){"${model.title} could not load on this phone. Try Qwen 2.5 0.5B if memory is limited."}
    return engine.generate(prompt)
   } finally { engine.unload() }
  }
  val online=hasValidatedInternet(c)
  if(!online && localModelId==null) error("No internet connection and no downloaded local Qwen model is selected. Select Qwen in AI API Manager to use JARVIS offline.")
  val localAt=if(localModelId==null)-1 else if(!online) 0 else localPriority(c,providers.size)
  val total=providers.size+(if(localModelId!=null)1 else 0)
  for(slot in 0 until total) {
   if(slot==localAt) {
    try {
     val answer = tryLocal()
     rememberLastUsed(c, "local_qwen", localModelId ?: "local")
     return answer
    }
    catch(error:Exception) {
     val detail="Local Qwen: "+(error.message ?: "model inference failed").take(220)
     failures.add(detail)
     if(!online) throw IllegalStateException("JARVIS is offline and local Qwen could not generate a reply. "+detail,error)
    }
    continue
   }
   val cloudIndex=if(localModelId!=null && slot>localAt)slot-1 else slot
   val entry=providers.getOrNull(cloudIndex) ?: continue
   var connection:java.net.HttpURLConnection?=null
   try {
    val requestStartedAt=android.os.SystemClock.elapsedRealtime()
    val url=if(entry.provider.format=="gemini") URL(entry.endpoint.trimEnd('/')+"/"+entry.model+":generateContent?key="+java.net.URLEncoder.encode(entry.apiKey,"UTF-8")) else URL(entry.endpoint)
    val h=(url.openConnection() as java.net.HttpURLConnection).apply{requestMethod="POST";connectTimeout=8000;readTimeout=readTimeoutMs;doOutput=true;setRequestProperty("Content-Type","application/json")}
    connection=h
    val body=when(entry.provider.format){
     "gemini"->JSONObject().put("contents",JSONArray().put(JSONObject().put("role","user").put("parts",JSONArray().put(JSONObject().put("text",prompt.take(12000)))))).put("systemInstruction",JSONObject().put("parts",JSONArray().put(JSONObject().put("text",system)))).put("generationConfig",JSONObject().put("temperature",0.5).put("maxOutputTokens",maxTokens))
     "anthropic"->JSONObject().put("model",entry.model).put("max_tokens",maxTokens).put("system",system).put("messages",JSONArray().put(JSONObject().put("role","user").put("content",prompt.take(12000))))
     else->JSONObject().put("model",entry.model).put("messages",JSONArray().put(JSONObject().put("role","system").put("content",system)).put(JSONObject().put("role","user").put("content",prompt.take(12000)))).put("temperature",if(complexTask)0.25 else 0.5).put("max_tokens",maxTokens)
    }
    if(entry.provider.format=="anthropic"){h.setRequestProperty("x-api-key",entry.apiKey);h.setRequestProperty("anthropic-version","2023-06-01")}
    else if(entry.provider.format!="gemini") h.setRequestProperty("Authorization","Bearer "+entry.apiKey)
    h.outputStream.use{it.write(body.toString().toByteArray(Charsets.UTF_8))}
    val code=h.responseCode
    val raw=(if(code in 200..299)h.inputStream else h.errorStream)?.bufferedReader()?.use{it.readText()}.orEmpty()
    val json=runCatching{JSONObject(raw)}.getOrElse{JSONObject()}
    check(code in 200..299){"HTTP $code: "+(json.optJSONObject("error")?.optString("message")?:json.optString("message","provider request failed"))}
    val answer=when(entry.provider.format){
     "gemini"->json.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")?.optJSONObject(0)?.optString("text").orEmpty()
     "anthropic"->json.optJSONArray("content")?.optJSONObject(0)?.optString("text").orEmpty()
     else->json.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content").orEmpty()
    }.trim()
    check(answer.isNotBlank()){"Provider returned an empty response."}
    rememberLatency(c,entry.provider.id,android.os.SystemClock.elapsedRealtime()-requestStartedAt)
    rememberLastUsed(c, entry.provider.id, entry.model)
    return answer
   }catch(error:Exception){ failures.add("${entry.provider.label}: ${error.message.orEmpty().take(180)}") }
   finally{connection?.disconnect()}
  }
  throw IllegalStateException("All fallback options failed. Attempts:\n"+failures.joinToString("\n"))
 }
 fun save(c:Context,providerId:String,key:String,model:String,endpoint:String) {
  val p=catalog.firstOrNull{it.id==providerId} ?: error("Select a supported AI platform.")
  
  require(model.isNotBlank()){"Enter the model ID."}
  val url=(endpoint.ifBlank{p.endpoint}).trim()
  require(url.startsWith("https://")){"Use a valid HTTPS API endpoint."}
  val old=entries(c).toMutableList()
  val existing=old.indexOfFirst{it.provider.id==providerId}
  val id=if(existing>=0)old[existing].id else providerId+"_"+System.currentTimeMillis()
  val finalKey=key.trim().ifBlank{if(existing>=0)old[existing].apiKey else error("Enter the API key.")}
  val entry=Entry(id,p,finalKey,model.trim(),url)
  if(existing>=0)old[existing]=entry else old.add(entry)
  write(c,old)
 }
 fun remove(c:Context,id:String){write(c,entries(c).filterNot{it.id==id})}
 fun move(c:Context,id:String,delta:Int){
  val list=entries(c).toMutableList();val from=list.indexOfFirst{it.id==id};val to=from+delta
  if(from<0||to !in list.indices)return
  val item=list.removeAt(from);list.add(to,item);write(c,list)
 }
 fun replaceAll(c:Context,list:List<Entry>){ write(c,list) }
 private fun write(c:Context,list:List<Entry>){
  val a=JSONArray()
  list.forEach{a.put(JSONObject().put("id",it.id).put("provider",it.provider.id).put("key",encrypt(it.apiKey)).put("model",it.model).put("endpoint",it.endpoint))}
  check(prefs(c).edit().putBoolean("legacy_migrated",true).putString("entries",a.toString()).commit()){"Could not save API list."}
 }
 private fun encrypt(v:String):String{
  val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key())
  return Base64.encodeToString(cipher.iv+cipher.doFinal(v.toByteArray(Charsets.UTF_8)),Base64.NO_WRAP)
 }
 private fun decrypt(v:String):String{
  val bytes=Base64.decode(v,Base64.NO_WRAP);require(bytes.size>12)
  val cipher=Cipher.getInstance("AES/GCM/NoPadding")
  cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes.copyOfRange(0,12)))
  return cipher.doFinal(bytes.copyOfRange(12,bytes.size)).toString(Charsets.UTF_8)
 }
 private fun key():SecretKey{
  val ks=java.security.KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
  (ks.getKey(ALIAS,null) as? SecretKey)?.let{return it}
  val generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore")
  generator.init(KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setRandomizedEncryptionRequired(true).build())
  return generator.generateKey()
 }
}
