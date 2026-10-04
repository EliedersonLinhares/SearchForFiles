package com.esl.searchforfiles.actions.renameFile;

import com.esl.searchforfiles.localization.I18N;

import java.util.List;

public class RenameTag {
    public final String code;        // token inserido no texto, ex: "<inc Nr>"
    public final String description; // exibido na JList

    public RenameTag(String code, String description) {
        this.code        = code;
        this.description = description;
    }

    @Override
    public String toString() { return code + "  —  " + description; }

    /** Conjunto padrão de tags disponíveis. */
    public static List<RenameTag> defaults() {
        return List.of(
                new RenameTag("<inc Nr>", I18N.get("renameTag.type1.description")),
                new RenameTag("<inc Alpha>", I18N.get("renameTag.type2.description")),
                new RenameTag(I18N.get("renameTag.typ3.code"), I18N.get("renameTag.type3.description")),
                new RenameTag(I18N.get("renameTag.typ4.code"),      I18N.get("renameTag.type4.description")),
                new RenameTag("<ext>",       I18N.get("renameTag.type5.description")),
                new RenameTag(I18N.get("renameTag.typ6.code"), I18N.get("renameTag.type6.description"))
        );
    }

//    public static List<RenameTag> defaults() {
//        return List.of(
//                new RenameTag("<inc Nr>",    "número incremental (01, 02…)"),
//                new RenameTag("<inc Alpha>", "letra incremental (a, b, c…)"),
//                new RenameTag("<ad. pasta>", "nome da pasta pai"),
//                new RenameTag("<data>",      "data atual (yyyyMMdd)"),
//                new RenameTag("<ext>",       "extensão original"),
//                new RenameTag("<nome orig>", "nome original sem extensão")
//        );
//    }
}
