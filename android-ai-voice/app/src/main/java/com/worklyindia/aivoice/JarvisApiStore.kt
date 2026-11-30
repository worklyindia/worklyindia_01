package com.worklyindia.aivoice

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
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
 fun entries(c:Context):List<Entry> = runCatching {
  val a=JSONArray(prefs(c).getString("entries","[]") ?: "[]")
  (0 until a.length()).mapNotNull { i ->
   val o=a.optJSONObject(i) ?: return@mapNotNull null
   val p=catalog.firstOrNull{it.id==o.optString("provider")} ?: return@mapNotNull null
   val secret=o.optString("key")
   val key=runCatching{decrypt(secret)}.getOrNull().orEmpty()
   if(key.isBlank()) null else Entry(o.optString("id"),p,key,o.optString("model",p.model),o.optString("endpoint",p.endpoint))
  }
 }.getOrDefault(emptyList())
 fun save(c:Context,providerId:String,key:String,model:String,endpoint:String) {
  val p=catalog.firstOrNull{it.id==providerId} ?: error("Select a supported AI platform.")
  require(key.isNotBlank()){"Enter the API key."}
  require(model.isNotBlank()){"Enter the model ID."}
  val url=(endpoint.ifBlank{p.endpoint}).trim()
  require(url.startsWith("https://")){"Use a valid HTTPS API endpoint."}
  val old=entries(c).toMutableList()
  val existing=old.indexOfFirst{it.provider.id==providerId}
  val id=if(existing>=0)old[existing].id else providerId+"_"+System.currentTimeMillis()
  val entry=Entry(id,p,key.trim(),model.trim(),url)
  if(existing>=0)old[existing]=entry else old.add(entry)
  write(c,old)
 }
 fun remove(c:Context,id:String){write(c,entries(c).filterNot{it.id==id})}
 fun move(c:Context,id:String,delta:Int){
  val list=entries(c).toMutableList();val from=list.indexOfFirst{it.id==id};val to=from+delta
  if(from<0||to !in list.indices)return
  val item=list.removeAt(from);list.add(to,item);write(c,list)
 }
 private fun write(c:Context,list:List<Entry>){
  val a=JSONArray()
  list.forEach{a.put(JSONObject().put("id",it.id).put("provider",it.provider.id).put("key",encrypt(it.apiKey)).put("model",it.model).put("endpoint",it.endpoint))}
  check(prefs(c).edit().putString("entries",a.toString()).commit()){"Could not save API list."}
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
