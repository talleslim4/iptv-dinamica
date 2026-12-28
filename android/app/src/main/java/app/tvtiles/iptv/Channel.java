package app.tvtiles.iptv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Um canal e seus espelhos (fontes), na ordem em que devem ser tentados.
 * O player cai para a próxima fonte quando uma falha.
 */
public class Channel {

    public final String name;
    public final String logo;
    public final String group;
    public final List<Fonte> fontes;
    /**
     * Canais do catálogo "tv" do addon Stremio que correspondem a este canal (mesmo nome normalizado).
     * A fonte extra é resolvida no addon quando o canal é aberto/zapeado (ver Stremio.resolverCanal) e
     * entra em {@link #fontes} com o campo "origem" preenchido. Vazia nos demais canais.
     */
    public final List<String> stremioLive = new ArrayList<>();

    public Channel(String name, String logo, String group, List<Fonte> fontes) {
        this.name = name;
        this.logo = logo;
        this.group = group;
        this.fontes = new ArrayList<>(fontes);
    }

    public Channel(String name, String logo, String group, String url) {
        this(name, logo, group, Collections.singletonList(new Fonte(url, null, null)));
    }

    public Channel(String name, String logo, String group, String url, String referer, String userAgent) {
        this(name, logo, group, Collections.singletonList(new Fonte(url, referer, userAgent)));
    }

    public String url() {
        return fontes.isEmpty() ? "" : fontes.get(0).url;
    }

    public String referer() {
        return fontes.isEmpty() ? null : fontes.get(0).referer;
    }

    public String userAgent() {
        return fontes.isEmpty() ? null : fontes.get(0).userAgent;
    }

    public String qualidade() {
        for (Fonte f : fontes) {
            if (f.qualidade != null && !f.qualidade.isEmpty()) {
                return f.qualidade;
            }
        }
        return null;
    }
}
