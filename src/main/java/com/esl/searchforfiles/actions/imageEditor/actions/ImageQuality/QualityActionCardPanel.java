package com.esl.searchforfiles.actions.imageEditor.actions.ImageQuality;



import com.esl.searchforfiles.actions.imageEditor.ActionCardPanel;
import com.esl.searchforfiles.actions.imageEditor.ImageEditorFrame;
import com.esl.searchforfiles.configuration.UIConfig;
import com.esl.searchforfiles.localization.I18N;

import javax.swing.*;
import java.awt.*;
import java.util.function.Consumer;

public class QualityActionCardPanel extends ActionCardPanel {

    private static final int CARD_HEIGHT = 120;

    private final ImageQualityAction qualityAction;
    private final ImageEditorFrame   editorFrame;

    // Painéis alternativos (CardLayout troca conforme o formato)
    private static final String CARD_JPEG = "jpeg";
    private static final String CARD_PNG  = "png";

    private final JPanel    modeCards  = new JPanel(new CardLayout());
    private final JLabel    formatLabel = new JLabel();
    private JSlider jpegSlider, pngSlider;
    private JLabel  jpegValueLabel, pngValueLabel;

    public QualityActionCardPanel(ImageQualityAction action,
                                  ImageEditorFrame editorFrame,
                                  Consumer<ActionCardPanel> onRemove) {
        super(action, onRemove);
        this.qualityAction = action;
        this.editorFrame   = editorFrame;

        remove(getComponent(1));
        add(buildPanel(), BorderLayout.CENTER);

        setMaximumSize(new Dimension(Integer.MAX_VALUE, CARD_HEIGHT));
        revalidate();
        repaint();
    }

    // ── UI ────────────────────────────────────────────────────────

    private JPanel buildPanel() {
        JPanel root = new JPanel(new GridBagLayout());
        root.setBorder(BorderFactory.createEmptyBorder(6, 10, 8, 10));

        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(3, 3, 3, 3);
        g.anchor = GridBagConstraints.WEST;

        // ── Linha 0: badge de formato detectado ───────────────────
        g.gridy = 0; g.gridx = 0; g.weightx = 0;
        g.fill  = GridBagConstraints.NONE;
        root.add(makeLabel(I18N.get("imageQualityAction.root.makeLabel")), g);

        styleFormatLabel();
        g.gridx = 1; g.weightx = 1; g.gridwidth = 2;
        g.fill  = GridBagConstraints.HORIZONTAL;
        root.add(formatLabel, g);
        g.gridwidth = 1;

        // ── Linhas 1–2: CardLayout com slider específico ──────────
        modeCards.add(buildJpegCard(), CARD_JPEG);
        modeCards.add(buildPngCard(),  CARD_PNG);

        g.gridy = 1; g.gridx = 0; g.weightx = 1;
        g.gridwidth = 3; g.fill = GridBagConstraints.HORIZONTAL;
        root.add(modeCards, g);

        updateForFormat(qualityAction.getSourceFormat());
        return root;
    }

    // ── Card JPEG ─────────────────────────────────────────────────

    private JPanel buildJpegCard() {
        JPanel p = new JPanel(new GridBagLayout());

        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(2, 3, 2, 3);
        g.anchor = GridBagConstraints.WEST;

        JLabel name = makeLabel(I18N.get("imageQualityAction.buildJpegCard.name"));
        name.setPreferredSize(new Dimension(72, 16));
        g.gridx = 0; g.weightx = 0; g.fill = GridBagConstraints.NONE;
        p.add(name, g);

        jpegSlider = new JSlider(0, 100, qualityAction.getJpegQuality());
        jpegSlider.setFocusable(false);
        g.gridx = 1; g.weightx = 1; g.fill = GridBagConstraints.HORIZONTAL;
        p.add(jpegSlider, g);

        jpegValueLabel = new JLabel(qualityAction.getJpegQuality() + "%");
        styleValueLabel(jpegValueLabel);
        jpegValueLabel.setForeground(qualityColor(qualityAction.getJpegQuality()));
        g.gridx = 2; g.weightx = 0; g.fill = GridBagConstraints.NONE;
        p.add(jpegValueLabel, g);

        // Linha de dica
        g.gridy = 1; g.gridx = 0; g.gridwidth = 3; g.weightx = 1;
        g.fill = GridBagConstraints.HORIZONTAL;
        JLabel hint = makeLabel(I18N.get("imageQualityAction.buildJpegCard.hint"));
        p.add(hint, g);

        jpegSlider.addChangeListener(e -> {
            int v = jpegSlider.getValue();
            qualityAction.setJpegQuality(v);
            jpegValueLabel.setText(v + "%");
            jpegValueLabel.setForeground(qualityColor(v));
            refreshSummary();
            if (!jpegSlider.getValueIsAdjusting())
                editorFrame.requestPreviewRefresh();
        });

        return p;
    }

    // ── Card PNG ──────────────────────────────────────────────────

    private JPanel buildPngCard() {
        JPanel p = new JPanel(new GridBagLayout());

        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(2, 3, 2, 3);
        g.anchor = GridBagConstraints.WEST;

        JLabel name = makeLabel(I18N.get("imageQualityAction.buildPngCard.name"));
        name.setPreferredSize(new Dimension(72, 16));
        g.gridx = 0; g.weightx = 0; g.fill = GridBagConstraints.NONE;
        p.add(name, g);

        pngSlider = new JSlider(0, 9, qualityAction.getPngCompression());
        pngSlider.setBackground(new Color(50, 50, 50));
        pngSlider.setFocusable(false);
        pngSlider.setMajorTickSpacing(1);
        pngSlider.setPaintTicks(true);
        g.gridx = 1; g.weightx = 1; g.fill = GridBagConstraints.HORIZONTAL;
        p.add(pngSlider, g);

        pngValueLabel = new JLabel(qualityAction.getPngCompression() + "/9");
        styleValueLabel(pngValueLabel);
        g.gridx = 2; g.weightx = 0; g.fill = GridBagConstraints.NONE;
        p.add(pngValueLabel, g);

        // Linha de dica
        g.gridy = 1; g.gridx = 0; g.gridwidth = 3; g.weightx = 1;
        g.fill = GridBagConstraints.HORIZONTAL;
        JLabel hint = makeLabel(I18N.get("imageQualityAction.buildPngCard.hint"));
        p.add(hint, g);

        pngSlider.addChangeListener(e -> {
            int v = pngSlider.getValue();
            qualityAction.setPngCompression(v);
            pngValueLabel.setText(v + "/9");
            refreshSummary();
            if (!pngSlider.getValueIsAdjusting())
                editorFrame.requestPreviewRefresh();
        });

        return p;
    }

    // ── Troca de formato ──────────────────────────────────────────

    /**
     * Chamado pelo frame ao navegar entre imagens com formatos diferentes.
     */
    public void updateForFormat(ImageQualityAction.SourceFormat format) {
        CardLayout cl = (CardLayout) modeCards.getLayout();
        if (format == ImageQualityAction.SourceFormat.PNG) {
            cl.show(modeCards, CARD_PNG);
            formatLabel.setText(I18N.get("imageQualityAction.updateForFormat.formatLabel1"));
            formatLabel.setForeground(new Color(100, 180, 255));
        } else {
            cl.show(modeCards, CARD_JPEG);
            String name = format == ImageQualityAction.SourceFormat.JPEG ? "JPEG" : "JPEG (fallback)";
            formatLabel.setText(name + I18N.get("imageQualityAction.updateForFormat.formatLabel2"));
            formatLabel.setForeground(new Color(255, 180, 80));
        }
    }

    // ── Helpers ───────────────────────────────────────────────────

    private void styleFormatLabel() {
        formatLabel.setFont(UIConfig.FONT_DEFAULT);
        formatLabel.setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 0));
    }

    private static void styleValueLabel(JLabel l) {
        l.setFont(UIConfig.FONT_DEFAULT);
        l.setPreferredSize(new Dimension(38, 16));
        l.setHorizontalAlignment(SwingConstants.RIGHT);
    }

    private static Color qualityColor(int q) {
        if (q >= 80) return new Color(100, 200, 100);
        if (q >= 50) return new Color(220, 180,  60);
        return new Color(220, 80, 80);
    }

    private static JLabel makeLabel(String text) {
        JLabel l = new JLabel(text);
        l.setFont(UIConfig.FONT_DEFAULT);
        return l;
    }
}