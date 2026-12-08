package com.faciligo.explainme.data.achat

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.faciligo.explainme.data.prefs.Prefs

/**
 * Déblocage complet par un achat unique (Google Play Billing).
 *
 * L'appli est gratuite au téléchargement et offre [Prefs.ESSAI_OFFERT] explications ;
 * ensuite il faut débloquer. Le droit d'accès vient de Google Play, pas de l'appli :
 * `queryPurchasesAsync` le rétablit après une réinstallation ou sur un autre téléphone.
 * Les préférences n'en gardent qu'une copie, pour que l'appli fonctionne hors ligne.
 */
class Achat(
    private val context: Context,
    private val prefs: Prefs,
    private val journaliser: (String) -> Unit,
) {
    private var details: ProductDetails? = null
    private var onChangement: (() -> Unit)? = null

    /** Copie locale : autorise l'usage hors ligne, Google Play restant la référence. */
    val debloque: Boolean get() = prefs.debloque

    /** Prix formaté dans la monnaie de l'utilisateur, ou null si Play n'a pas répondu. */
    val prix: String? get() = details?.oneTimePurchaseOfferDetails?.formattedPrice

    private val surAchats = PurchasesUpdatedListener { resultat, achats ->
        when {
            resultat.responseCode == BillingClient.BillingResponseCode.OK && achats != null ->
                achats.forEach { traiter(it) }
            resultat.responseCode == BillingClient.BillingResponseCode.USER_CANCELED ->
                journaliser("achat annulé par l'utilisateur")
            else -> journaliser("achat : code ${resultat.responseCode} ${resultat.debugMessage}")
        }
    }

    private val client: BillingClient = BillingClient.newBuilder(context)
        .setListener(surAchats)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    fun connecter(onChangement: () -> Unit) {
        this.onChangement = onChangement
        if (client.isReady) {
            rafraichir()
            return
        }
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(resultat: BillingResult) {
                if (resultat.responseCode != BillingClient.BillingResponseCode.OK) {
                    journaliser("facturation indisponible : ${resultat.responseCode} ${resultat.debugMessage}")
                    return
                }
                interrogerProduit()
                rafraichir()
            }

            override fun onBillingServiceDisconnected() {
                // Reconnexion automatique demandée à la construction : rien à faire.
            }
        })
    }

    /** Rétablit le droit d'accès : réinstallation, nouveau téléphone, achat hors ligne. */
    fun rafraichir() {
        if (!client.isReady) return
        client.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()
        ) { resultat, achats ->
            if (resultat.responseCode != BillingClient.BillingResponseCode.OK) return@queryPurchasesAsync
            val possede = achats.any {
                it.products.contains(PRODUIT) && it.purchaseState == Purchase.PurchaseState.PURCHASED
            }
            achats.forEach { traiter(it) }
            if (prefs.debloque != possede) {
                prefs.debloque = possede
                journaliser("droit d'accès ${if (possede) "confirmé" else "absent"}")
                onChangement?.invoke()
            }
        }
    }

    private fun interrogerProduit() {
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(PRODUIT)
                        .setProductType(BillingClient.ProductType.INAPP)
                        .build()
                )
            )
            .build()
        client.queryProductDetailsAsync(params) { resultat, liste ->
            if (resultat.responseCode != BillingClient.BillingResponseCode.OK) {
                journaliser("produit introuvable : ${resultat.responseCode} ${resultat.debugMessage}")
                return@queryProductDetailsAsync
            }
            details = liste.productDetailsList.firstOrNull()
            journaliser("produit lu : ${details?.productId} ${prix ?: "sans prix"}")
            onChangement?.invoke()
        }
    }

    /** Ouvre l'écran d'achat de Google Play. Vrai si l'écran a pu être ouvert. */
    fun acheter(activity: Activity): Boolean {
        val d = details ?: run {
            journaliser("achat impossible : détails du produit absents")
            return false
        }
        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(
                listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d).build())
            )
            .build()
        val resultat = client.launchBillingFlow(activity, params)
        return resultat.responseCode == BillingClient.BillingResponseCode.OK
    }

    /**
     * Un achat doit être confirmé sous trois jours, sinon Google Play le rembourse
     * automatiquement.
     */
    private fun traiter(achat: Purchase) {
        if (!achat.products.contains(PRODUIT)) return
        if (achat.purchaseState != Purchase.PurchaseState.PURCHASED) return

        if (!prefs.debloque) {
            prefs.debloque = true
            journaliser("déblocage accordé")
            onChangement?.invoke()
        }
        if (!achat.isAcknowledged) {
            client.acknowledgePurchase(
                AcknowledgePurchaseParams.newBuilder().setPurchaseToken(achat.purchaseToken).build()
            ) { r -> journaliser("confirmation de l'achat : ${r.responseCode}") }
        }
    }

    fun fermer() {
        onChangement = null
    }

    companion object {
        /** Doit correspondre à l'identifiant créé dans la Play Console. */
        const val PRODUIT = "explainme_complet"
    }
}
