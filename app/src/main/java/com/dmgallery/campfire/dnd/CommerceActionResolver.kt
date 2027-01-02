package com.dmgallery.campfire.dnd

import com.dmgallery.campfire.*

/**
 * Deterministic, Room-grounded commerce & transfer resolver (Phase A + Phase B).
 *
 * Rules:
 * - Questions and negotiation talk ("how much", "better deal", "would you take", "?") NEVER mutate state.
 * - Only explicit buy, sell, pay, or give actions resolve and commit atomically through [StoryRepository].
 * - Buy price uses faction-adjusted [EffectiveShopItem.effectiveBuyPrice] anchored to base catalog cost.
 * - Sell price formula (deterministic, never model-invented, never inflated by faction buy multiplier):
 *   1. Match item against present shop base catalogs or standard DndRulesEngine catalogs (case-insensitive):
 *      `floor(baseCostGp * 0.5).coerceAtLeast(1)`.
 *   2. If unlisted in any catalog: flat deterministic baseline of `1` unit of currency.
 * - Conversation commerce binds strictly to `scopedMerchantNpcId` when inside NPC conversation,
 *   handles quantities (`1..20` and number words), and resolves shorthand ("I'll take 1") only when
 *   unambiguously anchored to a single catalog item or a single recently discussed catalog item.
 */
object CommerceActionResolver {

    data class CommerceAttemptResult(
        val handled: Boolean,
        val resolved: TradeResolutionResult? = null,
        val outcomeForNarrator: String = "",
        val semanticActionKey: String = "",
        val confirmationBadge: String = ""
    )

    private val WORD_NUMBERS = mapOf(
        "a" to 1, "an" to 1, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5,
        "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10
    )

    private val WARE_INQUIRY_REGEX = Regex(
        "\\b(what\\s+do\\s+you\\s+(?:have\\s+(?:for\\s+sale|to\\s+sell|in\\s+stock)|sell|carry|offer)|" +
            "what\\s+are\\s+you\\s+selling|" +
            "what'?s\\s+(?:for\\s+sale|in\\s+stock|on\\s+offer|on\\s+the\\s+menu)|" +
            "show\\s+me\\s+(?:your\\s+)?(?:wares|goods|stock|items|catalog|menu|prices)|" +
            "browse\\s+(?:your\\s+)?(?:wares|goods|shop|stall|stock|inventory)?|" +
            "look\\s+at\\s+(?:your\\s+)?(?:wares|goods|stock|inventory)|" +
            "got\\s+(?:anything|any\\s+wares|goods)\\s+(?:for\\s+sale|to\\s+sell)|" +
            "how\\s+much\\s*[?.!]*$)",
        RegexOption.IGNORE_CASE
    )

    private val ITEM_PRICE_INQUIRY_REGEX = Regex(
        "^(?:how\\s+much\\s+(?:is|are|for)\\s+|what(?:'s|\\s+is|\\s+are)\\s+the\\s+price(?:s)?\\s+(?:of|for)\\s+|" +
            "how\\s+much\\s+(?:does|do)\\s+|do\\s+you\\s+(?:sell|have|carry|stock)\\s+)(?:a|an|the|some|any)?\\s*([a-z][a-z0-9\\s'\\-]{1,36}?)(?:\\s+(?:cost|go\\s+for|sell\\s+for|run))?[?.!\"']*$",
        RegexOption.IGNORE_CASE
    )

    sealed class PriceInquiryResult {
        data object None : PriceInquiryResult()
        data class GeneralCatalog(val shopName: String, val listing: String) : PriceInquiryResult()
        data class ExactPriceHit(
            val itemName: String,
            val price: Int,
            val currencyWord: String,
            val formattedPrice: String
        ) : PriceInquiryResult()
        data class NotSold(val requestedItem: String) : PriceInquiryResult()
        data class ServiceRefused(val keeperName: String) : PriceInquiryResult()
        data object NotAMerchant : PriceInquiryResult()
    }

    /**
     * Read-only catalog / exact-price inquiry resolver shared by dialog and DM browse paths.
     * NEVER mutates gold, inventory, or Room state.
     */
    fun resolveCatalogOrPriceInquiry(
        playerInput: String,
        shop: DmStateShop?,
        currencySingular: String,
        currencyPlural: String
    ): PriceInquiryResult {
        val clean = playerInput.trim().trim('"', '\'').trim()
        if (clean.isBlank()) return PriceInquiryResult.None

        val itemMatch = ITEM_PRICE_INQUIRY_REGEX.find(clean)
        val isGeneralWare = WARE_INQUIRY_REGEX.containsMatchIn(clean) ||
            Regex("^how\\s+much[?.!\\s]*$", RegexOption.IGNORE_CASE).matches(clean)

        if (itemMatch == null && !isGeneralWare) return PriceInquiryResult.None

        if (shop == null) return PriceInquiryResult.NotAMerchant
        if (shop.serviceRefused) return PriceInquiryResult.ServiceRefused(shop.keeperName.ifBlank { "the merchant" })

        val cSing = currencySingular.ifBlank { "coin" }
        val cPlur = currencyPlural.ifBlank { "coins" }

        if (itemMatch != null) {
            val requestedRaw = itemMatch.groupValues[1]
                .replace(Regex("\\s+(?:cost|here|please|now|today)$", RegexOption.IGNORE_CASE), "")
                .trim()
                .trim('.', ',', '?', '!', '"', '\'')
            val lowerReq = requestedRaw.lowercase()
            if (requestedRaw.isNotBlank() && lowerReq !in setOf("it", "that", "those", "them", "this", "these", "everything", "stuff", "anything", "wares", "goods", "stock")) {
                val matchedItem = matchCatalogItem(requestedRaw, shop.effectiveCatalog.map { shop to it })?.second
                return if (matchedItem != null) {
                    val unitWord = if (matchedItem.effectiveBuyPrice == 1) cSing else cPlur
                    PriceInquiryResult.ExactPriceHit(
                        itemName = matchedItem.name,
                        price = matchedItem.effectiveBuyPrice,
                        currencyWord = unitWord,
                        formattedPrice = "${matchedItem.effectiveBuyPrice} $unitWord"
                    )
                } else {
                    PriceInquiryResult.NotSold(requestedRaw)
                }
            }
        }

        if (shop.effectiveCatalog.isEmpty()) return PriceInquiryResult.NotAMerchant
        val listing = shop.effectiveCatalog.joinToString(", ") { item ->
            val unitWord = if (item.effectiveBuyPrice == 1) cSing else cPlur
            "${item.name} (${item.effectiveBuyPrice} $unitWord)"
        }
        return PriceInquiryResult.GeneralCatalog(shop.displayName, listing)
    }

    /**
     * Amendment 4: verifies that BOTH the requested item name (or core distinctive token)
     * AND the exact formatted committed price appear together in the spoken reply.
     */
    fun matchesExactPricePostCheck(reply: String, hit: PriceInquiryResult.ExactPriceHit): Boolean {
        val low = reply.lowercase()
        val itemLow = hit.itemName.lowercase()
        val itemTokens = itemLow.split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 3 && it !in setOf("the", "and", "for", "with", "mug", "pot", "bag") }
        val hasItem = low.contains(itemLow) || itemTokens.any { tok -> Regex("\\b${Regex.escape(tok)}s?\\b").containsMatchIn(low) }
        val priceNum = Regex.escape(hit.price.toString())
        val currencyStem = Regex.escape(hit.currencyWord.lowercase().trimEnd('s'))
        val hasFormattedPrice = Regex("\\b$priceNum\\s+$currencyStem(?:s)?\\b", RegexOption.IGNORE_CASE).containsMatchIn(low)
        return hasItem && hasFormattedPrice
    }

    private val NEGOTIATION_OR_QUESTION_REGEX = Regex(
        "\\b(how\\s+much|what\\s+do\\s+you\\s+(?:sell|have|charge|want)|what'?s\\s+the\\s+price|" +
            "better\\s+deal|cut\\s+me\\s+a\\s+deal|lower\\s+the\\s+price|too\\s+expensive|too\\s+much|" +
            "would\\s+you\\s+take|will\\s+you\\s+take|could\\s+you\\s+do|can\\s+we\\s+make|" +
            "haggle|bargain|negotiate|browse|window\\s+shop|look\\s+at\\s+(?:your\\s+)?wares|show\\s+me\\s+what)\\b",
        RegexOption.IGNORE_CASE
    )

    private val POLITE_BUY_REQUEST_REGEX = Regex(
        "^(?:(?:can|could|may)\\s+i\\s+(?:get|have|buy|purchase)|let\\s+me\\s+(?:get|have|buy))\\s+(.+)$",
        RegexOption.IGNORE_CASE
    )

    private val EXPLICIT_BUY_REGEX = Regex(
        "^(?:i\\s+(?:want\\s+to\\s+|will\\s+|'ll\\s+)?|i'?ll\\s+|ill\\s+|please\\s+)?(?:buy|purchase|get\\s+me|give\\s+me|have)\\s+(.+)$",
        RegexOption.IGNORE_CASE
    )

    private val SHORTHAND_TAKE_REGEX = Regex(
        "^(?:i'?ll\\s+|ill\\s+|i\\s+will\\s+)?(?:take|have)\\s+(\\d+|one|two|three|four|five|six|seven|eight|nine|ten|a|an)(?:\\s+(?:of\\s+(?:those|them|that)|(.+)))?$",
        RegexOption.IGNORE_CASE
    )

    private val TRAILING_COURTESY_REGEX = Regex(
        "(?:[,\\s]+(?:please|pls|thanks|thank\\s+you|if\\s+you\\s+would|if\\s+you\\s+please|for\\s+me|right\\s+now|now|mate|friend|pal|keeper|barkeep|merchant))+$",
        RegexOption.IGNORE_CASE
    )

    private val LEADING_ARTICLE_REGEX = Regex(
        "^(?:a|an|the|some|of)\\s+",
        RegexOption.IGNORE_CASE
    )

    private fun cleanItemPhrase(raw: String): String {
        var s = raw.trim().trimEnd('.', '!', '?', ',')
        s = s.replace(TRAILING_COURTESY_REGEX, "").trim()
        s = s.replace(Regex("\\s+(?:for\\s+\\d+.*|from\\s+.+)$", RegexOption.IGNORE_CASE), "").trim()
        s = s.replace(TRAILING_COURTESY_REGEX, "").trim()
        s = s.replace(LEADING_ARTICLE_REGEX, "").trim()
        return s
    }

    private fun singularizeToken(tok: String): String {
        val low = tok.lowercase()
        return when {
            low.length > 4 && low.endsWith("ies") -> low.dropLast(3) + "y"
            low.length > 4 && (low.endsWith("ches") || low.endsWith("shes") || low.endsWith("xes") || low.endsWith("zes")) -> low.dropLast(2)
            low.length > 3 && low.endsWith("s") && !low.endsWith("ss") -> low.dropLast(1)
            else -> low
        }
    }

    private fun matchCatalogItem(
        rawItemTarget: String,
        openMerchantItems: List<Pair<DmStateShop, EffectiveShopItem>>
    ): Pair<DmStateShop, EffectiveShopItem>? {
        val reqClean = cleanItemPhrase(rawItemTarget)
        if (reqClean.isBlank()) return null
        val reqLow = reqClean.lowercase()
        val reqSingular = reqLow.split(Regex("[^a-z0-9]+"))
            .filter { it.isNotBlank() }
            .joinToString(" ") { singularizeToken(it) }

        // 1. Exact full name match
        openMerchantItems.firstOrNull { (_, item) ->
            item.name.equals(reqClean, ignoreCase = true)
        }?.let { return it }

        // 2. Direct substring match
        val directMatches = openMerchantItems.filter { (_, item) ->
            val itemLow = item.name.lowercase()
            itemLow.contains(reqLow) || reqLow.contains(itemLow)
        }
        if (directMatches.size == 1) return directMatches.first()

        // 3. Singularized phrase or token match (e.g. "ales" -> "ale" -> "Mug of Common Ale")
        val stopWords = setOf("of", "the", "and", "in", "for", "with", "mug", "cup", "bottle", "vial", "pitcher", "pack", "set", "pair")
        val reqTokens = reqSingular.split(" ").filter { it.length >= 3 && it !in stopWords }
        if (reqTokens.isEmpty()) return directMatches.firstOrNull()

        val tokenMatches = openMerchantItems.filter { (_, item) ->
            val itemTokens = item.name.lowercase()
                .split(Regex("[^a-z0-9]+"))
                .filter { it.isNotBlank() }
                .map { singularizeToken(it) }
                .toSet()
            reqTokens.all { rt -> rt in itemTokens }
        }
        // Only resolve when unambiguous (exactly 1 matching item); otherwise return null to ask for clarification
        return if (tokenMatches.size == 1) tokenMatches.first() else null
    }

    val BROWSE_MERCHANT_REGEX = Regex(
        "^\\s*(?:browse|peruse|look\\s+at|check\\s+out)\\s+(?:the\\s+)?(.+?)\\s*[.!?]*$",
        RegexOption.IGNORE_CASE
    )

    fun isWareInquiry(input: String): Boolean =
        WARE_INQUIRY_REGEX.containsMatchIn(input.trim()) ||
            ITEM_PRICE_INQUIRY_REGEX.containsMatchIn(input.trim())

    private val EXPLICIT_SELL_REGEX = Regex(
        "^(?:i\\s+(?:want\\s+to\\s+|will\\s+|'ll\\s+)?|please\\s+)?sell\\s+(?:my\\s+)?(.+)$",
        RegexOption.IGNORE_CASE
    )

    private val EXPLICIT_PAY_REGEX = Regex(
        "^(?:i\\s+(?:want\\s+to\\s+|will\\s+|'ll\\s+)?|please\\s+)?(?:pay|give|hand(?:\\s+over)?|tip|bribe)\\s+(?:(?:to\\s+)?([A-Za-z][A-Za-z'\\- ]{1,30}?)\\s+)?(\\d+)\\s*([A-Za-z ]{0,24})?(?:\\s+(?:to|for)\\s+(.+))?$",
        RegexOption.IGNORE_CASE
    )

    private val EXPLICIT_GIVE_ITEM_REGEX = Regex(
        "^(?:i\\s+(?:want\\s+to\\s+|will\\s+|'ll\\s+)?|please\\s+)?(?:give|hand(?:\\s+over)?)\\s+(?:my\\s+|a\\s+|an\\s+|the\\s+)?(.+?)\\s+to\\s+(.+)$",
        RegexOption.IGNORE_CASE
    )

    private val LEADING_QTY_REGEX = Regex(
        "^(\\d+|one|two|three|four|five|six|seven|eight|nine|ten|a|an|the|some)\\s+(?:x\\s+)?(.+)$",
        RegexOption.IGNORE_CASE
    )

    private fun parseQuantityAndItem(raw: String): Pair<Int, String> {
        val cleaned = raw.trim()
        val m = LEADING_QTY_REGEX.find(cleaned) ?: return 1 to cleaned
        val token = m.groupValues[1].lowercase()
        val rest = m.groupValues[2].trim()
        if (rest.isBlank()) return 1 to cleaned
        val qty = token.toIntOrNull()?.coerceIn(1, 20)
            ?: WORD_NUMBERS[token]
            ?: 1
        return qty to rest
    }

    /**
     * Exact deterministic sell price formula (anchored strictly to base catalog cost, never faction buy multiplier):
     * `floor(baseCatalogCostGp * 0.5).coerceAtLeast(1)` if matched in present shop base catalogs or
     * built-in DndRulesEngine catalogs; otherwise flat `1` unit of currency.
     */
    fun computeDeterministicSellPrice(
        itemName: String,
        presentShops: List<DmStateShop> = emptyList()
    ): Int {
        val target = itemName.trim().lowercase()
        val allCatalogItems = buildList {
            presentShops.forEach { addAll(it.catalog) }
            addAll(DndRulesEngine.blacksmithCatalog())
            addAll(DndRulesEngine.apothecaryCatalog())
            addAll(DndRulesEngine.tavernCatalog())
        }
        val matched = allCatalogItems.firstOrNull { it.name.equals(target, ignoreCase = true) }
            ?: allCatalogItems.firstOrNull {
                val n = it.name.lowercase()
                target.contains(n) || n.contains(target)
            }
        return if (matched != null && matched.costGp > 0) {
            ConsequenceEngine.deterministicSellPrice(matched.costGp)
        } else {
            1
        }
    }

    fun isNegotiationOrQuestion(input: String): Boolean {
        val trimmed = input.trim()
        if (NEGOTIATION_OR_QUESTION_REGEX.containsMatchIn(trimmed)) return true
        // Amendment 6: "Can I get 2 ales?" is an explicit polite buy despite the '?';
        // all other question-mark sentences remain non-buying questions.
        if (trimmed.contains("?")) {
            val withoutQ = trimmed.trimEnd('?', '.', '!', ' ')
            if (POLITE_BUY_REQUEST_REGEX.containsMatchIn(withoutQ) &&
                !Regex("\\b(how\\s+much|price|cost|discount|cheaper|better\\s+deal|would\\s+you|what\\s+if)\\b", RegexOption.IGNORE_CASE).containsMatchIn(withoutQ)
            ) {
                return false
            }
            return true
        }
        return false
    }

    suspend fun tryResolve(
        repo: StoryRepository,
        campaignId: String,
        playerInput: String,
        snapshot: DmStateSnapshot,
        scopedMerchantNpcId: String? = null,
        recentConversationLines: List<String> = emptyList()
    ): CommerceAttemptResult {
        val rawTrimmed = playerInput.trim()
        if (rawTrimmed.isBlank()) return CommerceAttemptResult(handled = false)
        // Questions, hypotheticals, negations, and negotiation talk NEVER mutate state
        // (except explicit polite buy requests like "Can I get 2 ales?").
        if (isNegotiationOrQuestion(rawTrimmed)) {
            return CommerceAttemptResult(handled = false)
        }
        val trimmed = rawTrimmed.trimEnd('.', '!', '?').trim()
        val isPoliteBuy = POLITE_BUY_REQUEST_REGEX.containsMatchIn(trimmed)
        if (!isPoliteBuy && ConsequenceEngine.isHypotheticalOrNegated(trimmed)) {
            return CommerceAttemptResult(handled = false)
        }
        if (isPoliteBuy && Regex("\\b(don'?t|do\\s+not|won'?t|never|what\\s+if|would\\s+you)\\b", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)) {
            return CommerceAttemptResult(handled = false)
        }

        val scopedShops = if (!scopedMerchantNpcId.isNullOrBlank()) {
            snapshot.presentShops.filter { it.keeperNpcId == scopedMerchantNpcId }
        } else {
            snapshot.presentShops
        }
        val scopedNpc = scopedMerchantNpcId?.let { id -> snapshot.presentNpcs.firstOrNull { it.id == id } }

        // Helper to resolve a purchase against scopedShops
        suspend fun executeBuy(quantity: Int, rawItemTarget: String): CommerceAttemptResult {
            val allMerchantItems = scopedShops.flatMap { shop ->
                shop.effectiveCatalog.map { item -> shop to item }
            }
            if (allMerchantItems.isEmpty()) {
                val who = scopedNpc?.displayName?.takeIf { it.isNotBlank() } ?: "No merchant here"
                val msg = if (scopedNpc != null) {
                    "$who has no wares for sale; nothing bought and currency is unchanged."
                } else {
                    "No merchant here has wares for sale; nothing bought and currency is unchanged."
                }
                return CommerceAttemptResult(
                    handled = true,
                    resolved = TradeResolutionResult(false, msg, failureReason = "NO_SHOP"),
                    outcomeForNarrator = "$msg State plainly in character that you have nothing to sell; do NOT invent a shop, item, or price.",
                    confirmationBadge = "[No sale: $msg]"
                )
            }
            if (scopedShops.all { it.serviceRefused }) {
                val keeper = scopedShops.first().keeperName.ifBlank { scopedNpc?.displayName ?: "The merchant" }
                val msg = "$keeper refuses to do business with you; nothing bought and currency is unchanged."
                return CommerceAttemptResult(
                    handled = true,
                    resolved = TradeResolutionResult(false, msg, failureReason = "SERVICE_REFUSED"),
                    outcomeForNarrator = msg,
                    confirmationBadge = "[No sale: $msg]"
                )
            }
            val openMerchantItems = scopedShops.filter { !it.serviceRefused }.flatMap { shop ->
                shop.effectiveCatalog.map { item -> shop to item }
            }
            val cleanedTarget = cleanItemPhrase(rawItemTarget)
            val matchedEntry = if (cleanedTarget.isBlank()) {
                // Shorthand ("I'll take 1"): resolve ONLY if unambiguously 1 item in catalog or 1 item mentioned in last 2 turns
                when {
                    openMerchantItems.size == 1 -> openMerchantItems.first()
                    else -> {
                        val recentText = recentConversationLines.takeLast(4).joinToString(" ").lowercase()
                        val discussed = openMerchantItems.filter { (_, item) ->
                            recentText.contains(item.name.lowercase())
                        }
                        if (discussed.size == 1) discussed.first() else null
                    }
                }
            } else {
                matchCatalogItem(cleanedTarget, openMerchantItems)
            }

            if (matchedEntry == null) {
                val available = openMerchantItems.take(5).joinToString(", ") { (_, item) ->
                    "${item.name} (${item.effectiveBuyPrice} ${snapshot.currencyPlural})"
                }
                val msg = if (cleanedTarget.isBlank()) {
                    "Clarify which item you want to buy (available here: $available); nothing bought and currency is unchanged."
                } else {
                    "No merchant here sells \"$cleanedTarget\" (available here: $available); nothing bought and currency is unchanged."
                }
                return CommerceAttemptResult(
                    handled = true,
                    resolved = TradeResolutionResult(false, msg, failureReason = "ITEM_NOT_SOLD"),
                    outcomeForNarrator = "$msg Do NOT invent items or quote prices outside the committed catalog.",
                    confirmationBadge = "[No sale: $msg]"
                )
            }
            val (shop, shopItem) = matchedEntry
            val res = repo.resolveTradePurchase(
                campaignId = campaignId,
                itemName = shopItem.name,
                quantity = quantity,
                unitPrice = shopItem.effectiveBuyPrice,
                merchantName = shop.keeperName.ifBlank { shop.displayName },
                locationId = snapshot.locationId,
                merchantNpcId = shop.keeperNpcId
            )
            val totalCost = quantity * shopItem.effectiveBuyPrice
            val badge = if (res.success) {
                "[Purchased ${quantity}x ${shopItem.name} for $totalCost ${snapshot.currencyPlural}]"
            } else {
                "[No sale: ${res.summary}]"
            }
            return CommerceAttemptResult(
                handled = true,
                resolved = res,
                outcomeForNarrator = res.summary,
                semanticActionKey = if (res.success) "buy:${shopItem.name.lowercase()}" else "",
                confirmationBadge = badge
            )
        }

        // 0. Polite explicit buy request ("Can I get 2 ales?", "Could I have a stew please")
        val politeBuyMatch = POLITE_BUY_REQUEST_REGEX.find(trimmed)
        if (politeBuyMatch != null) {
            val rawPayload = cleanItemPhrase(politeBuyMatch.groupValues[1])
            val isQuestWord = Regex("\\b(job|quest|contract|offer|mission|task|bounty|work|info|information|directions|help)\\b", RegexOption.IGNORE_CASE)
                .containsMatchIn(rawPayload)
            if (rawPayload.isNotBlank() && !isQuestWord && (scopedMerchantNpcId != null || scopedShops.isNotEmpty())) {
                val (qty, rawTarget) = parseQuantityAndItem(rawPayload)
                if (rawTarget.isNotBlank()) {
                    return executeBuy(qty, rawTarget)
                }
            }
        }

        // 0b. Shorthand "I'll take 1" / "ill take 2 ales please" (never hijack quest acceptance like "I'll take the job")
        val shorthandMatch = SHORTHAND_TAKE_REGEX.find(trimmed)
        if (shorthandMatch != null) {
            val qtyToken = shorthandMatch.groupValues[1].lowercase()
            val itemPart = cleanItemPhrase(shorthandMatch.groupValues[2])
            val isQuestWord = Regex("\\b(job|quest|contract|offer|mission|task|bounty|work)\\b", RegexOption.IGNORE_CASE)
                .containsMatchIn(itemPart)
            if (!isQuestWord && (scopedMerchantNpcId != null || scopedShops.isNotEmpty())) {
                val qty = qtyToken.toIntOrNull()?.coerceIn(1, 20) ?: WORD_NUMBERS[qtyToken] ?: 1
                return executeBuy(qty, itemPart)
            }
        }

        // 1. Explicit BUY / PURCHASE
        val buyMatch = EXPLICIT_BUY_REGEX.find(trimmed)
        if (buyMatch != null) {
            val rawPayload = cleanItemPhrase(buyMatch.groupValues[1])
            if (rawPayload.isBlank()) return CommerceAttemptResult(handled = false)
            val (qty, rawTarget) = parseQuantityAndItem(rawPayload)
            if (rawTarget.isBlank()) return CommerceAttemptResult(handled = false)
            return executeBuy(qty, rawTarget)
        }

        // 2. Explicit SELL
        val sellMatch = EXPLICIT_SELL_REGEX.find(trimmed)
        if (sellMatch != null) {
            val rawPayload = sellMatch.groupValues[1]
                .replace(Regex("\\s+(?:for\\s+\\d+.*|to\\s+.+)$", RegexOption.IGNORE_CASE), "")
                .trim()
            if (rawPayload.isBlank()) return CommerceAttemptResult(handled = false)
            val (qty, rawTarget) = parseQuantityAndItem(rawPayload)
            if (rawTarget.isBlank()) return CommerceAttemptResult(handled = false)

            val buyerShop = scopedShops.firstOrNull { !it.serviceRefused }
            if (scopedShops.isNotEmpty() && buyerShop == null) {
                val keeper = scopedShops.first().keeperName.ifBlank { scopedNpc?.displayName ?: "The merchant" }
                val msg = "$keeper refuses to buy from you; inventory and currency are unchanged."
                return CommerceAttemptResult(
                    handled = true,
                    resolved = TradeResolutionResult(false, msg, failureReason = "SERVICE_REFUSED"),
                    outcomeForNarrator = msg
                )
            }
            if (buyerShop == null) {
                val msg = if (scopedNpc != null) {
                    "${scopedNpc.displayName} is not a merchant and is not buying goods; inventory and currency are unchanged."
                } else {
                    "There is no merchant here buying goods; inventory and currency are unchanged."
                }
                return CommerceAttemptResult(
                    handled = true,
                    resolved = TradeResolutionResult(false, msg, failureReason = "NO_MERCHANT"),
                    outcomeForNarrator = msg
                )
            }
            val owned = snapshot.inventory.firstOrNull {
                it.name.equals(rawTarget, ignoreCase = true) ||
                    it.name.contains(rawTarget, ignoreCase = true) ||
                    rawTarget.contains(it.name, ignoreCase = true)
            }
            if (owned == null) {
                val msg = "You do not have \"$rawTarget\" in your inventory; nothing sold and currency is unchanged."
                return CommerceAttemptResult(
                    handled = true,
                    resolved = TradeResolutionResult(false, msg, failureReason = "ITEM_NOT_OWNED"),
                    outcomeForNarrator = msg
                )
            }
            val sellPrice = computeDeterministicSellPrice(owned.name, scopedShops)
            val res = repo.resolveTradeSale(
                campaignId = campaignId,
                itemName = owned.name,
                quantity = qty,
                unitPrice = sellPrice,
                merchantName = buyerShop.keeperName.ifBlank { buyerShop.displayName },
                locationId = snapshot.locationId,
                merchantNpcId = buyerShop.keeperNpcId
            )
            return CommerceAttemptResult(
                handled = true,
                resolved = res,
                outcomeForNarrator = res.summary,
                semanticActionKey = if (res.success) "sell:${owned.name.lowercase()}" else ""
            )
        }

        // 3. Explicit PAY <amount> <currency> [to <present NPC>]
        val payMatch = EXPLICIT_PAY_REGEX.find(trimmed)
        if (payMatch != null) {
            val leadingTarget = payMatch.groupValues[1].trim()
            val amount = payMatch.groupValues[2].toIntOrNull() ?: 0
            val unitText = payMatch.groupValues[3].trim().lowercase()
            val trailingTarget = payMatch.groupValues[4].trim()
            val validCurrencyUnit = unitText.isBlank() ||
                unitText.contains("gold") || unitText.contains("coin") || unitText.contains("credit") ||
                unitText.contains("gp") || unitText.contains("silver") ||
                unitText.contains(snapshot.currencySingular.lowercase()) ||
                unitText.contains(snapshot.currencyPlural.lowercase())
            if (amount > 0 && validCurrencyUnit) {
                val targetHint = listOf(leadingTarget, trailingTarget).firstOrNull { it.isNotBlank() }.orEmpty()
                val matchedNpc = if (!scopedMerchantNpcId.isNullOrBlank()) {
                    scopedNpc
                } else if (targetHint.isNotBlank()) {
                    snapshot.presentNpcs.firstOrNull { npc ->
                        targetHint.contains(npc.displayName, ignoreCase = true) ||
                            npc.displayName.split(" ").any { part ->
                                part.length >= 3 && targetHint.contains(part, ignoreCase = true)
                            }
                    }
                } else {
                    snapshot.presentNpcs.firstOrNull()
                }
                if (matchedNpc == null) {
                    val who = if (targetHint.isNotBlank()) targetHint else "anyone"
                    val msg = "No one matching \"$who\" is present here to accept payment; currency is unchanged."
                    return CommerceAttemptResult(
                        handled = true,
                        resolved = TradeResolutionResult(false, msg, failureReason = "RECIPIENT_ABSENT"),
                        outcomeForNarrator = msg
                    )
                }
                val res = repo.resolveCurrencyPayment(
                    campaignId = campaignId,
                    amount = amount,
                    recipientNpcId = matchedNpc.id,
                    recipientName = matchedNpc.displayName,
                    locationId = snapshot.locationId
                )
                return CommerceAttemptResult(
                    handled = true,
                    resolved = res,
                    outcomeForNarrator = res.summary,
                    semanticActionKey = if (res.success) "pay:${matchedNpc.id}" else ""
                )
            }
        }

        // 4. Explicit GIVE / HAND <owned item> to <present NPC>
        val giveMatch = EXPLICIT_GIVE_ITEM_REGEX.find(trimmed)
        if (giveMatch != null) {
            val rawItem = giveMatch.groupValues[1].trim()
            val rawRecipient = giveMatch.groupValues[2].trim()
            if (Regex("^\\d+\\b").containsMatchIn(rawItem)) return CommerceAttemptResult(handled = false)
            val owned = snapshot.inventory.firstOrNull {
                it.name.equals(rawItem, ignoreCase = true) ||
                    it.name.contains(rawItem, ignoreCase = true) ||
                    rawItem.contains(it.name, ignoreCase = true)
            }
            val matchedNpc = if (!scopedMerchantNpcId.isNullOrBlank()) {
                scopedNpc
            } else {
                snapshot.presentNpcs.firstOrNull { npc ->
                    rawRecipient.contains(npc.displayName, ignoreCase = true) ||
                        npc.displayName.split(" ").any { part ->
                            part.length >= 3 && rawRecipient.contains(part, ignoreCase = true)
                        }
                }
            }
            if (matchedNpc == null) {
                val msg = "\"$rawRecipient\" is not present here; inventory is unchanged."
                return CommerceAttemptResult(
                    handled = true,
                    resolved = TradeResolutionResult(false, msg, failureReason = "RECIPIENT_ABSENT"),
                    outcomeForNarrator = msg
                )
            }
            if (owned == null) {
                val msg = "You do not have \"$rawItem\" in your inventory; nothing given."
                return CommerceAttemptResult(
                    handled = true,
                    resolved = TradeResolutionResult(false, msg, failureReason = "ITEM_NOT_OWNED"),
                    outcomeForNarrator = msg
                )
            }
            val res = repo.resolveItemTransfer(
                campaignId = campaignId,
                itemName = owned.name,
                quantity = 1,
                recipientNpcId = matchedNpc.id,
                recipientName = matchedNpc.displayName,
                locationId = snapshot.locationId
            )
            return CommerceAttemptResult(
                handled = true,
                resolved = res,
                outcomeForNarrator = res.summary,
                semanticActionKey = if (res.success) "give:${matchedNpc.id}:${owned.name.lowercase()}" else ""
            )
        }

        return CommerceAttemptResult(handled = false)
    }
}
