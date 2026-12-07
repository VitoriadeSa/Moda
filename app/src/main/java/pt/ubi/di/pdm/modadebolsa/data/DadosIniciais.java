
package pt.ubi.di.pdm.modadebolsa.data;

import static pt.ubi.di.pdm.modadebolsa.data.ValoresTecido.*;

import androidx.room.RoomDatabase;
import androidx.sqlite.db.SupportSQLiteDatabase;

public final class DadosIniciais {

    private DadosIniciais() {
        // Esta classe não precisa de ser instanciada.
    }

    public static RoomDatabase.Callback callback() {
        return new RoomDatabase.Callback() {

            @Override
            public void onCreate(SupportSQLiteDatabase db) {
                super.onCreate(db);

                // =========================================
                // 1. CATEGORIAS DE MOLDES (ordem do wireframe)
                // =========================================

                String[] categorias = {
                        "Saias",
                        "Calças",
                        "T-Shirts",
                        "Blusas",
                };

                for (String categoria : categorias) {
                    db.execSQL(
                            "INSERT INTO CategoriaMolde (nomeCategoria) VALUES (?)",
                            new Object[]{categoria}
                    );
                }

                // =========================================
                // 2. MOLDES
                //    PDFs de exemplo em app/src/main/assets/moldes/
                //    (substituir pelos ficheiros reais com o mesmo nome)
                // =========================================

                //     categoria   nome                     dificuldade  tamanhos   ficheiro PDF
                molde(db, "Calças",   "Calças Wide Leg",       ALTA,  "34 a 46", "calcas-wide-leg.pdf");
                molde(db, "Calças",   "Calças Skinny",         MEDIA, "34 a 46", "calcas-skinny.pdf");
                molde(db, "Calças",   "Calças Straight Leg",   BAIXA, "34 a 48", "calcas-straight-leg.pdf");
                molde(db, "Calças",   "Calças Flared",         MEDIA, "34 a 46", "calcas-flared.pdf");
                molde(db, "Calças",   "Calças Balão",          ALTA,  "36 a 46", "calcas-balao.pdf");

                molde(db, "Saias",    "Saia Plissada",         MEDIA, "34 a 46", "saia-plissada.pdf");
                molde(db, "Saias",    "Saia Lápis",            BAIXA, "34 a 48", "saia-lapis.pdf");

                molde(db, "T-Shirts", "T-Shirt Básica",        BAIXA, "XS a XL", "tshirt-basica.pdf");
                molde(db, "T-Shirts", "T-Shirt Oversize",      BAIXA, "S a XL",  "tshirt-oversize.pdf");

                molde(db, "Blusas",   "Blusa com Folhos",      MEDIA, "34 a 44", "blusa-folhos.pdf");
                molde(db, "Blusas",   "Blusa Cruzada",         ALTA,  "34 a 44", "blusa-cruzada.pdf");

                // =========================================
                // 3. TECIDOS + CARACTERÍSTICAS
                //    (cada tecido tem a sua ficha de características)
                //    Imagens: colocar em app/src/main/assets/tecidos/
                // =========================================

                //            nome        imagem                         composição  caimento     elasticidade transparência amarrotab. durabilidade
                tecido(db, "Algodão",   "asset:tecidos/algodao.jpg",   ORGANICA,   RIGIDO,      BAIXA,       BAIXA,        MEDIA,      ALTA);
                tecido(db, "Linho",     "asset:tecidos/linho.jpg",     ORGANICA,   RIGIDO,      BAIXA,       MEDIA,        ALTA,       ALTA);
                tecido(db, "Elastano",  "asset:tecidos/elastano.jpg",  SINTETICA,  EQUILIBRADO, ALTA,        BAIXA,        BAIXA,      MEDIA);
                tecido(db, "Poliéster", "asset:tecidos/poliester.jpg", SINTETICA,  EQUILIBRADO, BAIXA,       BAIXA,        BAIXA,      ALTA);
                tecido(db, "Viscose",   "asset:tecidos/viscose.jpg",   MISTA,      FLUIDO,      BAIXA,       MEDIA,        ALTA,       MEDIA);
                tecido(db, "Lã",        "asset:tecidos/la.jpg",        ORGANICA,   EQUILIBRADO, MEDIA,       BAIXA,        BAIXA,      ALTA);
            }
        };
    }

    // =============================================
    // MÉTODOS AUXILIARES
    // =============================================

    private static final String CREDITOS_EXEMPLO = "Este molde pertence ao site exemplo.com.";

    /**
     * Imagem de pré-visualização do molde: tem o mesmo nome do PDF, mas .jpg,
     * e fica em app/src/main/assets/moldes/previews/.
     * Ex.: "saia-lapis.pdf" -> "asset:moldes/previews/saia-lapis.jpg"
     */
    static String imagemPreview(String ficheiroPdf) {
        return "asset:moldes/previews/" + ficheiroPdf.replaceAll("(?i)\\.pdf$", ".jpg");
    }

    private static void molde(
            SupportSQLiteDatabase db,
            String categoria,
            String nome,
            String dificuldade,
            String tamanhos,
            String ficheiroPdf) {

        db.execSQL(
                "INSERT INTO Molde (" +
                        "nomeMolde, idCategoria, creditos, pathImagem, " +
                        "pathDocumentoPDF, dificuldade, tamanhos, favorito" +
                        ") VALUES (" +
                        "?, " +
                        "(SELECT idCategoria FROM CategoriaMolde WHERE nomeCategoria = ? LIMIT 1), " +
                        "?, ?, ?, ?, ?, 0)",
                new Object[]{nome, categoria, CREDITOS_EXEMPLO,
                        imagemPreview(ficheiroPdf),
                        "asset:moldes/" + ficheiroPdf, dificuldade, tamanhos}
        );
    }

    /**
     * Insere a ficha de características e, logo a seguir, o tecido que aponta para ela.
     * Usa last_insert_rowid() em vez de procurar a ficha pelos valores: assim dois
     * tecidos com características iguais não colidem no índice UNIQUE de Tecido.
     */
    private static void tecido(
            SupportSQLiteDatabase db,
            String nome,
            String pathImagem,
            String composicao,
            String caimento,
            String elasticidade,
            String transparencia,
            String amarrotabilidade,
            String durabilidade) {

        db.execSQL(
                "INSERT INTO CaracteristicasTecido (" +
                        "composicao, caimento, elasticidade, " +
                        "transparencia, amarrotabilidade, durabilidade" +
                        ") VALUES (?, ?, ?, ?, ?, ?)",
                new Object[]{composicao, caimento, elasticidade,
                        transparencia, amarrotabilidade, durabilidade}
        );

        db.execSQL(
                "INSERT INTO Tecido (" +
                        "nome, pathDocumentoPDF, pathImagem, " +
                        "idCaracteristicasTecido, favorito" +
                        ") VALUES (?, NULL, ?, last_insert_rowid(), 0)",
                new Object[]{nome, pathImagem}
        );
    }
}
