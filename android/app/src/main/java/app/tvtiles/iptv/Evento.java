package app.tvtiles.iptv;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Um jogo/evento esportivo vindo da API pública do ESPN. */
public class Evento {

    public final long inicioMillis;
    public final String liga;
    public final String casa;
    public final String fora;
    public final String status;

    public Evento(long inicioMillis, String liga, String casa, String fora, String status) {
        this.inicioMillis = inicioMillis;
        this.liga = liga;
        this.casa = casa;
        this.fora = fora;
        this.status = status;
    }

    public String hora() {
        return new SimpleDateFormat("HH:mm", new Locale("pt", "BR")).format(new Date(inicioMillis));
    }

    public String dia() {
        return new SimpleDateFormat("dd/MM", new Locale("pt", "BR")).format(new Date(inicioMillis));
    }

    public String confronto() {
        return casa + " x " + fora;
    }
}
