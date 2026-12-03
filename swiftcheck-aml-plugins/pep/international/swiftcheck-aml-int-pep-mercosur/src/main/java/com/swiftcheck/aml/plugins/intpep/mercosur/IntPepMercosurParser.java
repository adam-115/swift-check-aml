package com.swiftcheck.aml.plugins.intpep.mercosur;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;

import org.pf4j.Extension;

/**
 * <b>int_pep_mercosur</b> – Tribunal administratif-laboral du Mercosur (TAL), site tprmercosur.org (Story 14, lien
 * 86 : organisations internationales listées par le Tribunal administratif du Conseil de l'Europe).
 *
 * <p>La page du TAL ({@code tal.htm}, hub) ne cite aucun nom. Les membres titulaires et suppléants sont lus dans les
 * résolutions GMC de désignation liées depuis cette page, déclarées une à une dans le paramètre {@code pages}, puis
 * empilés (voir {@link Resolutions}). Les résolutions publiées en scan seulement sont signalées
 * {@code SOURCE_BROKEN} (« OCR requis ») sans arrêter les autres.
 */
@Extension
public class IntPepMercosurParser extends IntlPepParser {

    static final String ID_PREFIX = "int-pep-mercosur";

    @Override
    protected String idPrefix() {
        return ID_PREFIX;
    }

    @Override
    protected String organization() {
        return "Mercosur – Administrative Labour Tribunal (TAL)";
    }

    @Override
    protected List<Member> extract(Page page) {
        try {
            if (page.path() == null || !isPdf(page.path())) {
                throw new IllegalStateException("une résolution GMC en PDF est attendue");
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return Resolutions.read(Text.pdfLines(page.path()));
    }

    @Override
    protected List<Found> finish(List<Found> found) {
        return Resolutions.stack(found);
    }
}
