package com.streamflixreborn.streamflix.adapters.viewholders

import android.content.Intent
import android.graphics.drawable.PictureDrawable
import android.view.View
import android.widget.Toast
import android.widget.PopupMenu
import android.widget.ImageView
import android.widget.EditText
import androidx.recyclerview.widget.RecyclerView
import androidx.viewbinding.ViewBinding
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import com.streamflixreborn.streamflix.R
import com.streamflixreborn.streamflix.databinding.ItemProviderMobileBinding
import com.streamflixreborn.streamflix.databinding.ItemProviderTvBinding
import com.streamflixreborn.streamflix.models.Provider
import com.streamflixreborn.streamflix.providers.AdaptiveCinemaProvider
import com.streamflixreborn.streamflix.providers.EndpointManagedProvider
import com.streamflixreborn.streamflix.providers.Provider as EngineProvider
import com.streamflixreborn.streamflix.providers.ProviderEndpointRegistry
import com.streamflixreborn.streamflix.utils.UserPreferences
import com.streamflixreborn.streamflix.utils.toActivity
import java.util.Locale
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ProviderViewHolder(
    private val _binding: ViewBinding
) : RecyclerView.ViewHolder(
    _binding.root
) {

    private val context = itemView.context
    private lateinit var provider: Provider

    fun bind(provider: Provider) {
        this.provider = provider

        when (_binding) {
            is ItemProviderMobileBinding -> displayMobileItem(_binding)
            is ItemProviderTvBinding -> displayTvItem(_binding)
        }
    }


    private fun displayMobileItem(binding: ItemProviderMobileBinding) {
        binding.root.apply {
            setOnClickListener {
                val retryEuro = provider.provider is com.streamflixreborn.streamflix.providers.EuroBase && !provider.endpointHealthy
                val endpointOverride = provider.endpointOverride.takeUnless { retryEuro }
                if (provider.origin == Provider.Origin.PASTEBIN && !provider.endpointHealthy && !retryEuro) {
                    Toast.makeText(context, "Provider Pastebin non disponibile", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (provider.origin == Provider.Origin.PASTEBIN && !endpointOverride.isNullOrBlank()) {
                    ProviderEndpointRegistry.selectRemote(provider.provider.name, endpointOverride)
                } else {
                    ProviderEndpointRegistry.selectOriginal(provider.provider.name)
                }
                (provider.provider as? EndpointManagedProvider)?.onEndpointSelectionChanged()
                UserPreferences.currentProvider = provider.provider
                context.toActivity()?.apply {
                    startActivity(
                        Intent(this, this::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                        }
                    )
                    finish()
                }
            }
            setOnLongClickListener {
                showProviderActions(binding.root)
                true
            }
        }
        
        binding.ivProviderFavorite.visibility = if (provider.isFavorite) android.view.View.VISIBLE else android.view.View.GONE

        loadProviderLogo(binding.ivProviderLogo)

        binding.tvProviderName.text = provider.name + "  ⟳"
        binding.root.contentDescription = "${provider.name}. Tieni premuto per Aggiorna provider, Inserisci link manuale, Ripristina link, Aggiorna tutti o Preferiti"

        binding.tvProviderLanguage.text = Locale.forLanguageTag(provider.language)
            .let { it.getDisplayLanguage(it) }
            .replaceFirstChar { it.titlecase() }
    }

    private fun displayTvItem(binding: ItemProviderTvBinding) {
        binding.root.apply {
            setOnClickListener {
                if (com.streamflixreborn.streamflix.providers.TvProviderProfile.current() ==
                    com.streamflixreborn.streamflix.providers.TvEngineGroupPolicy.Mode.CINESEARCH &&
                    com.streamflixreborn.streamflix.providers.TvEngineGroupPolicy.isVariant(provider.provider.name) &&
                    !provider.endpointHealthy) {
                    Toast.makeText(context, "Catalogo in verifica: tieni premuto per aggiornare", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val retryEuro = provider.provider is com.streamflixreborn.streamflix.providers.EuroBase && !provider.endpointHealthy
                val endpointOverride = provider.endpointOverride.takeUnless { retryEuro }
                if (provider.origin == Provider.Origin.PASTEBIN && !provider.endpointHealthy && !retryEuro) {
                    Toast.makeText(context, "Provider Pastebin non disponibile", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (provider.origin == Provider.Origin.PASTEBIN && !endpointOverride.isNullOrBlank()) {
                    ProviderEndpointRegistry.selectRemote(provider.provider.name, endpointOverride)
                } else {
                    ProviderEndpointRegistry.selectOriginal(provider.provider.name)
                }
                (provider.provider as? EndpointManagedProvider)?.onEndpointSelectionChanged()
                UserPreferences.currentProvider = provider.provider
                context.toActivity()?.apply {
                    startActivity(
                        Intent(this, this::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                        }
                    )
                    finish()
                }
            }
            setOnLongClickListener {
                showProviderActions(binding.root)
                true
            }
        }
        
        binding.ivProviderFavorite.visibility = if (provider.isFavorite) android.view.View.VISIBLE else android.view.View.GONE

        loadProviderLogo(binding.ivProviderLogo)

        binding.tvProviderName.text = provider.name + if (provider.endpointHealthy) "  ⟳" else " · in verifica  ⟳"
        binding.root.contentDescription = "${provider.name}. Tieni premuto per Aggiorna provider, Inserisci link manuale, Ripristina link, Aggiorna tutti o Preferiti"

        binding.tvProviderLanguage.text = Locale.forLanguageTag(provider.language)
            .let { it.getDisplayLanguage(it) }
            .replaceFirstChar { it.titlecase() }
    }

    private fun showProviderActions(anchor: View) {
        val item = provider
        PopupMenu(context, anchor).apply {
            menu.add(0, 1, 0, "Aggiorna provider")
            menu.add(0, 2, 1, "Aggiorna tutti")
            menu.add(0, 3, 2, if (item.isFavorite) "Rimuovi dai preferiti" else "Aggiungi ai preferiti")
            menu.add(0, 4, 3, "Inserisci / modifica link")
            menu.add(0, 5, 4, "Ripristina indirizzo automatico")
            menu.add(0, 6, 5, "Verifica pagine del provider")
            menu.add(0, 7, 6, "Verifica tutti i cataloghi")
            setOnMenuItemClickListener { menuItem ->
                when (menuItem.itemId) {
                    6, 7 -> {
                        val owner = context.toActivity() as? LifecycleOwner
                        if (owner != null) {
                            val all = menuItem.itemId == 7
                            val targets = if (all) EngineProvider.providers.keys.filterNot {
                                it is com.streamflixreborn.streamflix.providers.IptvProvider
                            } else listOf(item.provider)
                            val dialog = android.app.AlertDialog.Builder(context)
                                .setTitle("Nuovi titoli per pagina · 1–4")
                                .setMessage("Verifica in corso")
                                .setPositiveButton("Chiudi", null).show()
                            val task = owner.lifecycleScope.launch {
                                val lines = mutableListOf<String>()
                                for ((index, engine) in targets.withIndex()) {
                                    dialog.setMessage("Controllo ${index+1}/${targets.size} · ${engine.name}\n\n" +
                                        lines.joinToString("\n\n"))
                                    val result = ProviderEndpointRegistry.inspectCatalogue(engine, if (all) null else item.endpointOverride)
                                    lines.add("${engine.name} (${engine.language})\n$result")
                                }
                                dialog.setMessage(lines.joinToString("\n\n"))
                            }
                            dialog.setOnDismissListener { task.cancel() }
                        }
                        true
                    }
                    1 -> {
                        Toast.makeText(context, "Controllo ${item.name} in corso", Toast.LENGTH_SHORT).show()
                        val owner = context.toActivity() as? LifecycleOwner
                        val scope = owner?.lifecycleScope ?: CoroutineScope(Dispatchers.Main)
                        scope.launch {
                            val result = runCatching {
                                ProviderEndpointRegistry.refreshOne(item.provider, requestedEndpoint = item.endpointOverride)
                            }.getOrElse { error ->
                                ProviderEndpointRegistry.RefreshResult(item.provider.name, false, error.message ?: "Errore sconosciuto")
                            }
                            android.app.AlertDialog.Builder(context)
                                .setTitle("Verifica ${item.name}")
                                .setMessage("${if (result.success) "Funzionante" else "Non funzionante"}: ${result.message}")
                                .setPositiveButton("Chiudi", null)
                                .show()
                        }
                        true
                    }
                    2 -> {
                        Toast.makeText(context, "Aggiornamento provider avviato; massimo 3 verifiche simultanee", Toast.LENGTH_LONG).show()
                        val owner = context.toActivity() as? LifecycleOwner
                        val scope = owner?.lifecycleScope ?: CoroutineScope(Dispatchers.Main)
                        scope.launch {
                            val results = runCatching { ProviderEndpointRegistry.refreshAll(EngineProvider.providers.keys) }
                                .getOrElse { error ->
                                    android.app.AlertDialog.Builder(context)
                                        .setTitle("Aggiornamento non completato")
                                        .setMessage(error.message ?: "Errore durante la verifica")
                                        .setPositiveButton("Chiudi", null).show()
                                    emptyList()
                                }
                            if (results.isNotEmpty()) {
                                val valid = results.count { it.success }
                                val details = results.joinToString("\n") { r ->
                                    "${if (r.success) "✓" else "✗"} ${r.providerName}: ${r.message}"
                                }
                                android.app.AlertDialog.Builder(context)
                                    .setTitle("Provider verificati: $valid/${results.size}")
                                    .setMessage(details)
                                    .setPositiveButton("Chiudi", null)
                                    .show()
                            }
                        }
                        true
                    }
                    3 -> {
                        toggleFavorite(item)
                        val favorite = item.isFavorite
                        when (_binding) {
                            is ItemProviderMobileBinding -> _binding.ivProviderFavorite.visibility = if (favorite) View.VISIBLE else View.GONE
                            is ItemProviderTvBinding -> _binding.ivProviderFavorite.visibility = if (favorite) View.VISIBLE else View.GONE
                        }
                        true
                    }
                    4 -> {
                        showManualLinkDialog(item)
                        true
                    }
                    5 -> {
                        val owner = context.toActivity() as? LifecycleOwner
                        val scope = owner?.lifecycleScope ?: CoroutineScope(Dispatchers.Main)
                        Toast.makeText(context, "Verifica dell'indirizzo automatico in corso", Toast.LENGTH_SHORT).show()
                        scope.launch {
                            val result = try {
                                ProviderEndpointRegistry.restoreAutomatic(item.provider)
                            } catch (cancel: kotlinx.coroutines.CancellationException) {
                                throw cancel
                            } catch (_: Exception) {
                                ProviderEndpointRegistry.RefreshResult(item.provider.name, false, "Verifica non completata")
                            }
                            android.app.AlertDialog.Builder(context)
                                .setTitle(if (result.success) "Indirizzo ripristinato" else "Ripristino non completato")
                                .setMessage(result.message)
                                .setPositiveButton("Chiudi", null)
                                .show()
                        }
                        true
                    }
                    else -> false
                }
            }
            show()
        }
    }

    private fun showManualLinkDialog(item: Provider) {
        val engine = item.provider
        if (engine !is EndpointManagedProvider) {
            android.app.AlertDialog.Builder(context)
                .setTitle("Provider non compatibile")
                .setMessage("Per questo sito il cambio del solo indirizzo non basta: occorre integrare un motore di ricerca compatibile.")
                .setPositiveButton("Chiudi", null)
                .show()
            return
        }
        val field = EditText(context).apply {
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            hint = "https://sito.example"
            setText(ProviderEndpointRegistry.manualEndpoint(engine.name) ?: engine.baseUrl)
            selectAll()
            setPadding(30, 24, 30, 24)
        }
        val dialog = android.app.AlertDialog.Builder(context)
            .setTitle("Link manuale · ${engine.name}")
            .setMessage("Il link sarà applicato subito, anche se il sito non risponde. Resterà attivo fino alla modifica o al ripristino automatico.")
            .setView(field)
            .setNegativeButton("Annulla", null)
            .setPositiveButton("Applica subito", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val raw = field.text?.toString().orEmpty().trim()
                if(com.streamflixreborn.streamflix.providers.Lab209Compatibility.manual(raw)==null) {
                    field.error = "Inserisci il dominio o un indirizzo web pubblico senza parametri"
                    return@setOnClickListener
                }
                dialog.dismiss()
                Toast.makeText(context, "Salvataggio in corso", Toast.LENGTH_SHORT).show()
                val owner = context.toActivity() as? LifecycleOwner
                val scope = owner?.lifecycleScope ?: CoroutineScope(Dispatchers.Main)
                scope.launch {
                    val result = runCatching { ProviderEndpointRegistry.verifyAndSaveManual(engine, raw) }
                        .getOrElse { ProviderEndpointRegistry.RefreshResult(engine.name, false, it.message ?: "Errore durante la verifica") }
                    android.app.AlertDialog.Builder(context)
                        .setTitle(if (result.success) "Link salvato" else "Link non applicato")
                        .setMessage(result.message)
                        .setPositiveButton("Chiudi", null)
                        .show()
                }
            }
        }
        dialog.show()
    }

    private var logoJob:kotlinx.coroutines.Job?=null
    private fun loadProviderLogo(imageView: ImageView) {
        logoJob?.cancel()
        // Keep the only Adaptive Cinema visual override independent of remote logos.
        if (provider.provider === AdaptiveCinemaProvider) {
            imageView.setLayerType(View.LAYER_TYPE_NONE, null)
            Glide.with(context)
                .load(R.drawable.ic_adaptive_cinema_logo)
                .fitCenter()
                .into(imageView)
            return
        }
        val logo = provider.logo.takeIf { it.isNotEmpty() }
        val root = ProviderEndpointRegistry.manualEndpoint(provider.provider.name) ?: provider.endpointOverride ?: provider.provider.baseUrl
        val icon = runCatching { java.net.URI(root).resolve("/favicon.ico").toString() }.getOrNull()
            ?.takeIf { com.streamflixreborn.streamflix.providers.AdaptiveSourceRules.isPublicHttpUrl(it) }
        val owner=context.toActivity() as? LifecycleOwner
        if(owner!=null && provider.provider is EndpointManagedProvider) {
            val existing=provider.provider.logo
            logoJob=owner.lifecycleScope.launch {
                val choices=com.streamflixreborn.streamflix.providers.Lab209Logos.find(root)
                if(choices.isEmpty() || owner.lifecycle.currentState==androidx.lifecycle.Lifecycle.State.DESTROYED) return@launch
                val glide=Glide.with(imageView)
                val png=choices.filterNot { it.substringBefore('?').endsWith(".svg",true) }
                var fallback=glide.load(logo ?: existing).fitCenter().error(glide.load(icon).error(R.drawable.ic_provider_default_logo))
                for(url in png.asReversed()) fallback=glide.load(url).fitCenter().error(fallback)
                val svg=choices.firstOrNull()?.takeIf { it.substringBefore('?').endsWith(".svg",true) }
                if(svg==null) {
                    imageView.setLayerType(View.LAYER_TYPE_NONE,null)
                    fallback.into(imageView)
                } else {
                    imageView.setLayerType(View.LAYER_TYPE_SOFTWARE,null)
                    glide.`as`(PictureDrawable::class.java).load(svg).fitCenter().error(R.drawable.ic_provider_default_logo).into(imageView)
                }
            }
        }
        val isSvg = logo?.substringBefore("?")?.endsWith(".svg", ignoreCase = true) == true

        if (isSvg) {
            imageView.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            Glide.with(context)
                .`as`(PictureDrawable::class.java)
                .load(logo)
                .error(R.drawable.ic_provider_default_logo)
                .into(imageView)
        } else {
            imageView.setLayerType(View.LAYER_TYPE_NONE, null)
            Glide.with(context)
                .load(logo ?: icon ?: R.drawable.ic_provider_default_logo)
                .error(Glide.with(context).load(icon).fitCenter().error(R.drawable.ic_provider_default_logo))
                .fitCenter()
                .transition(DrawableTransitionOptions.withCrossFade())
                .into(imageView)
        }
    }
    
    private fun toggleFavorite(provider: Provider) {
        provider.isFavorite = !provider.isFavorite
        val favorites = UserPreferences.favoriteProviders.toMutableSet()
        if (provider.isFavorite) {
            favorites.add(provider.name)
        } else {
            favorites.remove(provider.name)
        }
        UserPreferences.favoriteProviders = favorites
    }
}
