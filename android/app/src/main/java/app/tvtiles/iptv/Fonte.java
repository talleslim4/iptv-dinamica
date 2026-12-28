package app.tvtiles.iptv;

/** Uma fonte (espelho) de um canal: URL + cabeçalhos que o CDN pode exigir. */
public class Fonte {

    public final String url;
    public final String referer;
    public final String userAgent;
    public final String qualidade;
    /** Nome do addon Stremio de onde a fonte veio (ex.: "FrostStream"); null nas fontes normais do app. */
    public final String origem;

    public Fonte(String url, String referer, String userAgent, String qualidade) {
        this(url, referer, userAgent, qualidade, null);
    }

    public Fonte(String url, String referer, String userAgent) {
        this(url, referer, userAgent, null, null);
    }

    /** Origem = null para as fontes normais; o nome do addon para as fontes extras do módulo Stremio. */
    public Fonte(String url, String referer, String userAgent, String qualidade, String origem) {
        this.url = mestre(url);
        this.referer = referer;
        this.userAgent = userAgent;
        this.qualidade = qualidade;
        this.origem = origem == null || origem.trim().isEmpty() ? null : origem.trim();
    }

    /** ".../240p-cc/index.m3u8" num playout Amagi: a variante fixa no fim do caminho. */
    private static final java.util.regex.Pattern VARIANTE_AMAGI = java.util.regex.Pattern.compile(
            "^(https?://[^/?#]+\\.amagi\\.tv/(?:[^?#]*/)?)[0-9]{3,4}p(?:-cc)?/index\\.m3u8(\\?.*)?$",
            java.util.regex.Pattern.CASE_INSENSITIVE);

    /**
     * Listas às vezes colam o endereço de uma qualidade só (a CazéTV vinha em 240p).
     * Nos playouts Amagi a playlist mestre fica em /playlist.m3u8 e lista todas as
     * qualidades; o ProxyHls escolhe a melhor que o aparelho e a rede aguentam.
     */
    static String mestre(String url) {
        if (url == null || url.indexOf("amagi.tv/") < 0) {
            return url;
        }
        java.util.regex.Matcher m = VARIANTE_AMAGI.matcher(url.trim());
        if (!m.matches()) {
            return url;
        }
        return m.group(1) + "playlist.m3u8" + (m.group(2) == null ? "" : m.group(2));
    }

    public boolean temCabecalhos() {
        return (referer != null && !referer.isEmpty())
                || (userAgent != null && !userAgent.isEmpty());
    }

    /**
     * A URL pode ser tentada pelo MediaPlayer?
     *
     * Algumas listas trazem formatos que este player nunca vai abrir: DASH
     * (.mpd, com ou sem DRM) e páginas/erros soltos em HTML ou .txt. Tentá-las
     * custa um timeout por canal aberto, então são descartadas na montagem do
     * catálogo e novamente na hora de tocar.
     */
    public static boolean utilizavel(String url) {
        if (url == null) {
            return false;
        }
        String limpo = url.trim().toLowerCase(java.util.Locale.ROOT);
        if (limpo.isEmpty()) {
            return false;
        }
        if (!limpo.startsWith("http://") && !limpo.startsWith("https://")) {
            return false;
        }
        String semQuery = limpo.split("\\?", 2)[0];
        return !semQuery.endsWith(".mpd")
                && !semQuery.endsWith(".txt")
                && !semQuery.endsWith(".htm")
                && !semQuery.endsWith(".html")
                && !semQuery.endsWith(".zip")
                && !semQuery.endsWith(".rar");
    }
}
