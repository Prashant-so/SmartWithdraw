package com.smartwithdraw.event;

import java.util.Locale;
import java.util.Optional;

public enum EventType {

    MONEY_RAIN("money-rain", "rain", true),
    GIFT_DROP("gift-drop", "gift", true),
    JACKPOT("jackpot", "jackpot", true),
    TAX_FREE("tax-free", "taxfree", false);

    private final String id;
    private final String messageKey;
    private final boolean costsMoney;

    EventType(String id, String messageKey, boolean costsMoney) {
        this.id = id;
        this.messageKey = messageKey;
        this.costsMoney = costsMoney;
    }

    /** Config/command name, e.g. "money-rain". */
    public String id() {
        return id;
    }

    /** Prefix of this event's message keys, e.g. "rain" -> rain-chat-1. */
    public String messageKey() {
        return messageKey;
    }

    /** True if the event pays notes out of the treasury. */
    public boolean costsMoney() {
        return costsMoney;
    }

    public static Optional<EventType> parse(String text) {

        if (text == null) return Optional.empty();

        String s = text.toLowerCase(Locale.ROOT).replace("-", "").replace("_", "");

        return switch (s) {
            case "moneyrain", "rain" -> Optional.of(MONEY_RAIN);
            case "giftdrop", "gift" -> Optional.of(GIFT_DROP);
            case "jackpot" -> Optional.of(JACKPOT);
            case "taxfree", "tax" -> Optional.of(TAX_FREE);
            default -> Optional.empty();
        };
    }
}
