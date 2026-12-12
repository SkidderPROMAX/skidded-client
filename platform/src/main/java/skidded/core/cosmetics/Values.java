package skidded.core.cosmetics;

/**
 * Les valeurs de tous les paramètres d'un {@link Schema}, rangées par {@link Param#index}. Une lecture est un accès à un tableau :
 * aucune allocation, aucun texte. Les valeurs sont écrites au chargement ({@link CosmeticsConfig}), jamais pendant le rendu ; un
 * objet Values déjà publié ne change plus.
 */
public final class Values {
    private final double[] num;
    private final String[] text;

    Values(int size) {
        num = new double[size];
        text = new String[size];
    }

    public boolean flag(Param p) {
        return num[p.index] != 0;
    }

    public int integer(Param p) {
        return (int) num[p.index];
    }

    public double num(Param p) {
        return num[p.index];
    }

    public String text(Param p) {
        return text[p.index];
    }

    void set(Param p, double value) {
        num[p.index] = value;
    }

    void set(Param p, String value) {
        text[p.index] = value;
    }

    Values copy() {
        Values v = new Values(num.length);
        System.arraycopy(num, 0, v.num, 0, num.length);
        System.arraycopy(text, 0, v.text, 0, text.length);
        return v;
    }
}
