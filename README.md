# Adaptive Advisor

App Android personale per la strategia **Adaptive Trend ibrida**: alle 17:20 QQQ3 (trend) o difensivo (50% oro ETC + 50% Treasury 7-10a) quando si e' in liquidita'; alle 21:50 dip-buy su MNQ e, in liquidita' senza dip-buy, IBS su MNQ per una seduta.

- Scarica il NDX da Yahoo (il prezzo di adesso fa da chiusura) e applica la regola con i parametri dell'autore:
  trend SMA200 +-3% e rendimento a 100 sedute +-5%; dip-buy con RSI(10) < 30 e SMA200 in salita su 50 sedute, stop -2%;
  dimensione 1 / 0,5 / 0 secondo la volatilita'.
- Dice cosa fare (COMPRA / VENDI / TIENI / NESSUN ORDINE) e quanti contratti: 3 x leva x dimensione x NAV / valore di 1 MNQ.
- **Non manda ordini**: si eseguono a mano sull'app IBKR.
- Promemoria 15 minuti prima della chiusura USA, registro delle operazioni condivisibile in CSV.

Il calcolo e' verificato identico a `qqq3_adaptive_ibrido.py` / `dip_mnq_telefono.py` (NDX 1985-2026).

L'APK si compila da solo a ogni modifica (scheda **Actions** -> ultima esecuzione -> *Adaptive-Advisor-apk*).
