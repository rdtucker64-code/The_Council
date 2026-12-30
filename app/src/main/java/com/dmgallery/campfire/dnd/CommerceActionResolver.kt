package com.dmgallery.campfire.dnd

import com.dmgallery.campfire.*

/**
 * Deterministic, Room-grounded commerce & transfer resolver.
 *
 * Rules:
 * - Questions and negotiation talk ("how much", "better deal", "would you take", "?") NEVER mutate state.
 * - Only explicit buy, sell, pay, or give actions resolve and commit atomically through [StoryRepository].
 * - Sell price formula (deterministic, never model-invented):
 *   1. Match item against present shop catalogs or standard DndRulesEngine catalogs (case-insensitive):
 *      `floor(catalogCostGp * 0.5).coerceAtLeast(1)`.
 *   2. If unlisted in any catalog: flat deterministic baseline of `1` unit of currency.
 */
object CommerceActionResolver {

    data class CommerceAttemptResult(
        val handled: Boolean,
        val resolved: TradeResolutionResult? = null,
        val outcomeForNarrator: String = ""
    )

    private val NEGOTIATION_OR_QUESTION_REGEX = Regex(
        "\\?|" +
            "\\b(how\\s+much|what\\s+do\\s+you\\s+(?:sell|have|charge|want)|what'?s\\s+the\\s+price|" +
            "better\\s+deal|cut\\s+me\\s+a\\s+deal|lower\\s+the\\s+price|too\\s+expensive|too\\s+much|" +
            "would\\s+you\\s+take|will\\s+you\\s+take|could\\s+you\\s+do|can\\s+you\\s+do|can\\s+we\\s+make|" +
            "haggle|bargain|negotiate|browse|window\\s+shop|look\\s+at\\s+(?:your\\s+)?wares|show\\s+me\\s+what)\\b",
        RegexOption.IGNORE_CASE
    )

    private val EXPLICIT_BUY_REGEX = Regex(
        "^(?:i\\s+(?:want\\s+to\\s+|will\\s+|'ll\\s+)?|please\\s+)?(?:buy|purchase)\\s+(?:a\\s+|an\\s+|the\\s+|some\\s+)?(.+)$",
        RegexOption.IGNORE_CASE
    )

    private val EXPLICIT_SELL_REGEX = Regex(
        "^(?:i\\s+(?:want\\s+to\\s+|will\\s+|'ll\\s+)?|please\\s+)?sell\\s+(?:my\\s+|a\\s+|an\\s+|the\\s+)?(.+)$",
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

    /**
     * Exact deterministic sell price formula:
     * `floor(catalogCostGp * 0.5).coerceAtLeast(1)` if matched in present shop catalogs or
     * built-in DndRulesEngine catalogs; otherwise flat `1` unit of currency (never model-invented).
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
            (matched.costGp / 2).coerceAtLeast(1)
        } else {
            1
        }
    }

    fun isNegotiationOrQuestion(input: String): Boolean =
        NEGOTIATION_OR_QUESTION_REGEX.containsMatchIn(input.trim())

    suspend fun tryResolve(
        repo: StoryRepository,
        campaignId: String,
        playerInput: String,
        snapshot: DmStateSnapshot
    ): CommerceAttemptResult {
        val trimmed = playerInput.trim().trimEnd('.', '!')
        if (trimmed.isBlank()) return CommerceAttemptResult(handled = false)
        // Condition 4: Questions and negotiation talk NEVER mutate state.
        if (isNegotiationOrQuestion(trimmed)) return CommerceAttemptResult(handled = false)

        // 1. Explicit BUY / PURCHASE
        val buyMatch = EXPLICIT_BUY_REGEX.find(trimmed)
        if (buyMatch != null) {
            val rawTarget = buyMatch.groupValues[1]
                .replace(Regex("\\s+(?:for\\s+\\d+.*|from\\s+.+)$", RegexOption.IGNORE_CASE), "")
                .trim()
            if (rawTarget.isBlank()) return CommerceAttemptResult(handled = false)

            val allMerchantItems = snapshot.presentShops.flatMap { shop ->
                shop.catalog.map { item -> shop to item }
            }
            if (allMerchantItems.isEmpty()) {
                val msg = "No merchant here has wares for sale; nothing bought and currency is unchanged."
                return CommerceAttemptResult(
                    handled = true,
                    resolved = TradeResolutionResult(false, msg, failureReason = "NO_SHOP"),
                    outcomeForNarrator = "$msg Do NOT invent a shop, item, or price."
                )
            }
            val matchedEntry = allMerchantItems.firstOrNull { (_, item) ->
                item.name.equals(rawTarget, ignoreCase = true)
            } ?: allMerchantItems.firstOrNull { (_, item) ->
                val itemLow = item.name.lowercase()
                val reqLow = rawTarget.lowercase()
                itemLow.contains(reqLow) || reqLow.contains(itemLow)
            }
            if (matchedEntry == null) {
                val available = allMerchantItems.take(5).joinToString(", ") { (_, item) ->
                    "${item.name} (${item.costGp} ${snapshot.currencyPlural})"
                }
                val msg = "No merchant here sells \"$rawTarget\" (available here: $available); nothing bought and currency is unchanged."
                return CommerceAttemptResult(
                    handled = true,
                    resolved = TradeResolutionResult(false, msg, failureReason = "ITEM_NOT_SOLD"),
                    outcomeForNarrator = "$msg Do NOT invent \"$rawTarget\" or quote a price for it."
                )
            }
            val (shop, shopItem) = matchedEntry
            val res = repo.resolveTradePurchase(
                campaignId = campaignId,
                itemName = shopItem.name,
                quantity = 1,
                unitPrice = shopItem.costGp,
                merchantName = shop.keeperName.ifBlank { shop.displayName },
                locationId = snapshot.locationId
            )
            return CommerceAttemptResult(
                handled = true,
                resolved = res,
                outcomeForNarrator = res.summary
            )
        }

        // 2. Explicit SELL
        val sellMatch = EXPLICIT_SELL_REGEX.find(trimmed)
        if (sellMatch != null) {
            val rawTarget = sellMatch.groupValues[1]
                .replace(Regex("\\s+(?:for\\s+\\d+.*|to\\s+.+)$", RegexOption.IGNORE_CASE), "")
                .trim()
            if (rawTarget.isBlank()) return CommerceAttemptResult(handled = false)

            val buyerShop = snapshot.presentShops.firstOrNull()
            if (buyerShop == null) {
                val msg = "There is no merchant here buying goods; inventory and currency are unchanged."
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
            val sellPrice = computeDeterministicSellPrice(owned.name, snapshot.presentShops)
            val res = repo.resolveTradeSale(
                campaignId = campaignId,
                itemName = owned.name,
                quantity = 1,
                unitPrice = sellPrice,
                merchantName = buyerShop.keeperName.ifBlank { buyerShop.displayName },
                locationId = snapshot.locationId
            )
            return CommerceAttemptResult(
                handled = true,
                resolved = res,
                outcomeForNarrator = res.summary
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
                val matchedNpc = if (targetHint.isNotBlank()) {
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
                    outcomeForNarrator = res.summary
                )
            }
        }

        // 4. Explicit GIVE / HAND <owned item> to <present NPC>
        val giveMatch = EXPLICIT_GIVE_ITEM_REGEX.find(trimmed)
        if (giveMatch != null) {
            val rawItem = giveMatch.groupValues[1].trim()
            val rawRecipient = giveMatch.groupValues[2].trim()
            // Skip numeric currency phrases already handled above
            if (Regex("^\\d+\\b").containsMatchIn(rawItem)) return CommerceAttemptResult(handled = false)
            val owned = snapshot.inventory.firstOrNull {
                it.name.equals(rawItem, ignoreCase = true) ||
                    it.name.contains(rawItem, ignoreCase = true) ||
                    rawItem.contains(it.name, ignoreCase = true)
            }
            val matchedNpc = snapshot.presentNpcs.firstOrNull { npc ->
                rawRecipient.contains(npc.displayName, ignoreCase = true) ||
                    npc.displayName.split(" ").any { part ->
                        part.length >= 3 && rawRecipient.contains(part, ignoreCase = true)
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
                outcomeForNarrator = res.summary
            )
        }

        return CommerceAttemptResult(handled = false)
    }
}
