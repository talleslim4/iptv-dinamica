package app.tvtiles.iptv;

/**
 * A mesma tela de canais, só com infantis, desenhos e animes (e nunca adultos).
 * O launcher abre esta tela pelo atalho "Kids".
 */
public class KidsActivity extends MainActivity {

    @Override
    protected boolean modoKids() {
        return true;
    }
}
