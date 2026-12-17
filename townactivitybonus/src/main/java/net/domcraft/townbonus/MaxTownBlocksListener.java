package net.domcraft.townbonus;

import com.palmergames.bukkit.towny.event.town.TownCalculateMaxTownBlocksEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

/**
 * Towny が「この町は何チャンク claim できるか」を数えるたびに、活動量ボーナスを上乗せする。
 *
 * <p>Towny のデータには一切書き込まない。イベントの戻り値を足すだけなので、
 * jar を抜けば次の計算から元の上限に戻る。</p>
 */
public final class MaxTownBlocksListener implements Listener {

    private final BonusService service;

    public MaxTownBlocksListener(BonusService service) {
        this.service = service;
    }

    // 他プラグインの加算・上書きの後に足したいので MONITOR ではなく HIGH。
    // （MONITOR は本来「変更しない」ためのもの）
    @EventHandler(priority = EventPriority.HIGH)
    public void onCalculate(TownCalculateMaxTownBlocksEvent event) {
        int bonus = service.bonusFor(event.getTown());
        if (bonus > 0) {
            event.setTownBlockCount(event.getTownBlockCount() + bonus);
        }
    }
}
