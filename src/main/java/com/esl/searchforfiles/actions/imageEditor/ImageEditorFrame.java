package com.esl.searchforfiles.actions.imageEditor;


import com.esl.searchforfiles.actions.imageEditor.actions.ImageAdjust.AdjustActionCardPanel;
import com.esl.searchforfiles.actions.imageEditor.actions.ImageAdjust.ImageAdjustAction;
import com.esl.searchforfiles.actions.imageEditor.actions.ImageBlurBrush.BlurBrushActionCardPanel;
import com.esl.searchforfiles.actions.imageEditor.actions.ImageBlurBrush.ImageBlurBrushAction;
import com.esl.searchforfiles.actions.imageEditor.actions.ImageBrushAdjust.BrushActionCardPanel;
import com.esl.searchforfiles.actions.imageEditor.actions.ImageBrushAdjust.ImageBrushAction;
import com.esl.searchforfiles.actions.imageEditor.actions.ImageCrop.CropActionCardPanel;
import com.esl.searchforfiles.actions.imageEditor.actions.ImageCrop.ImageCropAction;
import com.esl.searchforfiles.actions.imageEditor.actions.ImagePaintBrush.ImagePaintBrushAction;
import com.esl.searchforfiles.actions.imageEditor.actions.ImagePaintBrush.PaintBrushActionCardPanel;
import com.esl.searchforfiles.actions.imageEditor.actions.ImageQuality.ImageQualityAction;
import com.esl.searchforfiles.actions.imageEditor.actions.ImageQuality.QualityActionCardPanel;
import com.esl.searchforfiles.actions.imageEditor.actions.ImageResize.ImageResizeAction;
import com.esl.searchforfiles.actions.imageEditor.actions.ImageResize.ResizeActionCardPanel;
import com.esl.searchforfiles.actions.imageEditor.actions.ImageRotate.ImageRotateAction;
import com.esl.searchforfiles.actions.imageEditor.actions.ImageRotate.RotateActionCardPanel;
import com.esl.searchforfiles.actions.imageEditor.actions.ImageSketchFilter.ImageSketchAction;
import com.esl.searchforfiles.actions.imageEditor.actions.ImageSketchFilter.ImageSketchPanel;
import com.esl.searchforfiles.actions.imageEditor.saveActions.ActionPresetManager;
import com.esl.searchforfiles.configuration.UIConfig;
import com.esl.searchforfiles.localization.I18N;
import com.esl.searchforfiles.ui.FileItemPanel;
import com.esl.searchforfiles.ui.ResultsPanel;
import com.formdev.flatlaf.FlatClientProperties;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;
import java.util.List;

public class ImageEditorFrame extends JFrame implements I18N.LanguageChangeListener {

    // Resolução máxima do proxy de preview (px no lado maior)
    private static final int PREVIEW_MAX_PX = 1200;
    private static final double ZOOM_STEP = 0.15;
    private static final double ZOOM_MIN = 0.1;
    private static final double ZOOM_MAX = 5.0;

    private final ResultsPanel resultsPanel;

    // ── Imagens ────────────────────────────────────────────────────
    private final List<File> imageFiles;
    private final List<BufferedImage> images = new ArrayList<>();  // originais
    private final List<BufferedImage> previews = new ArrayList<>();  // proxies reduzidos

    private final List<ActionCardPanel> actionCards = new ArrayList<>();
    private final ImageSaveManager saveManager = new ImageSaveManager(this, () -> actionCards);

    private final Set<File> editedFiles = new LinkedHashSet<>();

    private SwingWorker<BufferedImage, Void> previewWorker;
    private int currentIndex = 0;

    // ── Zoom ───────────────────────────────────────────────────────
    private double zoomFactor = 1.0;   // relativo ao fitScale calculado por imagem
    private double fitScale = 1.0;   // escala que faz a imagem caber no painel

    // ── Widgets ────────────────────────────────────────────────────
    private ImagePreviewPanel imagePreviewPanel;  // ← substitui JLabel
    private JLabel counterLabel;
    private JLabel zoomLabel;
    private JButton prevBtn;
    private JButton nextBtn;
    private JPanel actionsContainer;
    private JLabel actionlbl;

    private boolean editActionPerformed = false;
    private ActionPresetManager actionPresetManager;

    // ══════════════════════════════════════════════════════════════
    // Construtor
    // ══════════════════════════════════════════════════════════════
    public ImageEditorFrame(Window owner, ResultsPanel resultsPanel, List<File> imageFiles) {
        super(I18N.get("imageEditorFrame.title1") + imageFiles.size() + I18N.get("imageEditorFrame.title2"));
        this.resultsPanel = resultsPanel;
        this.imageFiles = new ArrayList<>(imageFiles);

        actionPresetManager = new ActionPresetManager();

        if (owner != null) owner.setEnabled(false);

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(1400, 800);
        setMinimumSize(new Dimension(1400, 800));
        setLocationRelativeTo(owner);
        setLayout(new BorderLayout());
        setIconImages(UIConfig.IconsConfig(this));

        // No construtor, após as inicializações:
        resultsPanel.getFileExplorerSwing()
                .getController()
                .setEditInProgress(true);   // ← suspende auto-refresh

        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                if (owner != null) owner.setEnabled(true);
                owner.toFront();
                invalidateEditedThumbs();

                resultsPanel.getFileExplorerSwing()
                        .getController()
                        .resumeAfterEdit();

                if (editActionPerformed)
                    resultsPanel.getFileExplorerSwing()
                            .getSearchPanel().triggerSearch();

                resultsPanel.exitEditMode();
            }
        });


        loadImages();
        buildUI();
        showImage(0);
        setVisible(true);
        editActionPerformed = false;

        I18N.addLanguageChangeListener(this);
    }

    // ══════════════════════════════════════════════════════════════
    // Carregamento de imagens
    // ══════════════════════════════════════════════════════════════
    private void loadImages() {
        for (File f : imageFiles) {
            try {
                BufferedImage img = ImageIO.read(f);
                images.add(img);
                previews.add(img != null ? buildPreview(img) : null);
            } catch (Exception e) {
                images.add(null);
                previews.add(null);
            }
        }
    }

    private BufferedImage buildPreview(BufferedImage src) {
        int sw = src.getWidth(), sh = src.getHeight();
        int longest = Math.max(sw, sh);
        if (longest <= PREVIEW_MAX_PX) return src;

        double scale = (double) PREVIEW_MAX_PX / longest;
        int w = Math.max(1, (int) (sw * scale));
        int h = Math.max(1, (int) (sh * scale));

        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = out.createGraphics();
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g2.setRenderingHint(RenderingHints.KEY_RENDERING,
                RenderingHints.VALUE_RENDER_QUALITY);
        g2.drawImage(src, 0, 0, w, h, null);
        g2.dispose();
        return out;
    }

    // ══════════════════════════════════════════════════════════════
    // Construção da UI
    // ══════════════════════════════════════════════════════════════
    private void buildUI() {
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,
                buildLeftPanel(), buildRightPanel());
        split.setDividerLocation(850);
        split.setResizeWeight(1.0);
        split.setDividerSize(4);
        add(split, BorderLayout.CENTER);
    }

    // ── Painel esquerdo ────────────────────────────────────────────
    private JPanel buildLeftPanel() {
        JPanel panel = new JPanel(new BorderLayout());

        imagePreviewPanel = new ImagePreviewPanel();

        // JScrollPane permite rolar quando zoom > fitScale
        JScrollPane imgScroll = new JScrollPane(imagePreviewPanel);
        imgScroll.setBorder(BorderFactory.createEmptyBorder());
        imgScroll.getVerticalScrollBar().setUnitIncrement(16);
        imgScroll.getHorizontalScrollBar().setUnitIncrement(16);

        // Zoom pela rodinha — ignorado durante o modo crop
        imgScroll.addMouseWheelListener(e -> {
            if (imagePreviewPanel.isCropMode()) return;
            if (e.getWheelRotation() < 0) applyZoom(+ZOOM_STEP);
            else applyZoom(-ZOOM_STEP);
        });

        panel.add(imgScroll, BorderLayout.CENTER);
        panel.add(buildNavBar(), BorderLayout.SOUTH);
        return panel;
    }

    private JPanel buildNavBar() {
        JPanel wrapper = new JPanel(new BorderLayout());
        wrapper.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, UIConfig.foreground()));

        // ── Linha de navegação + zoom ──────────────────────────────
        JPanel navRow = new JPanel(new FlowLayout(FlowLayout.CENTER, 6, 6));

        prevBtn = makeIconBtn("◀");
        nextBtn = makeIconBtn("▶");

        counterLabel = new JLabel("1 / " + imageFiles.size());
        counterLabel.setFont(UIConfig.FONT_DEFAULT);

        prevBtn.addActionListener(e -> navigate(-1));
        nextBtn.addActionListener(e -> navigate(+1));

        JSeparator sep = new JSeparator(SwingConstants.VERTICAL);
        sep.setPreferredSize(new Dimension(1, 20));
        sep.setForeground(UIConfig.foreground());

        JButton zoomOutBtn = makeIconBtn("−");
        zoomOutBtn.setFont(UIConfig.FONT_DEFAULT);
        JButton zoomInBtn = makeIconBtn("+");
        zoomInBtn.setFont(UIConfig.FONT_DEFAULT);
        JButton zoomResetBtn = makeTextBtn("100%");
        zoomResetBtn.setPreferredSize(new Dimension(90, 28));
        zoomResetBtn.setFont(UIConfig.FONT_DEFAULT);

        zoomOutBtn.addActionListener(e -> applyZoom(-ZOOM_STEP));
        zoomInBtn.addActionListener(e -> applyZoom(+ZOOM_STEP));
        zoomResetBtn.addActionListener(e -> resetZoom());

        zoomLabel = new JLabel("100%");
        zoomLabel.setFont(UIConfig.FONT_DEFAULT);
        zoomLabel.setPreferredSize(new Dimension(40, 16));
        zoomLabel.setHorizontalAlignment(SwingConstants.CENTER);

        navRow.add(prevBtn);
        navRow.add(counterLabel);
        navRow.add(nextBtn);
        navRow.add(sep);
        navRow.add(zoomOutBtn);
        navRow.add(zoomResetBtn);
        navRow.add(zoomInBtn);
        navRow.add(zoomLabel);

        // ── Linha de ações (salvar / fechar) ──────────────────────
        JPanel closeRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
        closeRow.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, UIConfig.foreground()));
        JButton saveBtn  = UIConfig.makeHighlightedMediumBtn(I18N.get("imageEditorFrame.saveBtn.text"), I18N.get("imageEditorFrame.saveBtn.tooltip"),135,35);
        JButton saveAsBtn  = UIConfig.makeHighlightedMediumBtn(I18N.get("imageEditorFrame.saveAsBtn.text"), I18N.get("imageEditorFrame.saveAsBtn.tooltip"),155,35);


        JButton closeBtn = makeTextBtn(I18N.get("imageEditorFrame.closeBtn.text"),
                I18N.get("imageEditorFrame.closeBtn.tooltip"),
                "Slider.trackColor",
                "Component.error.borderColor");

        closeBtn.setFocusPainted(false);
        closeBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

        saveBtn.addActionListener(e -> saveAllImages2());
        saveAsBtn.addActionListener(e -> saveAllImagesAs2());
        closeBtn.addActionListener(e -> dispose());

        closeRow.add(saveBtn);
        closeRow.add(saveAsBtn);
        closeRow.add(closeBtn);

        wrapper.add(navRow, BorderLayout.CENTER);
        wrapper.add(closeRow, BorderLayout.SOUTH);
        return wrapper;
    }

    public ImagePreviewPanel getPreviewPanel() {
        return imagePreviewPanel;
    }

    // ── Painel direito ─────────────────────────────────────────────
    private JPanel buildRightPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, 0));
        panel.setPreferredSize(new Dimension(120, 0));


        JPanel topBar = new JPanel(new GridLayout(2, 2, 6, 4));   // ← era (1,2,6,0)
        topBar.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        JButton addBtn = makeTextBtn(I18N.get("imageEditorFrame.addBtn.text"),
                I18N.get("imageEditorFrame.addBtn.tooltip"),
                "Slider.trackColor",
                "Component.accentColor");
        JButton clearBtn = makeTextBtn(I18N.get("imageEditorFrame.clearBtn.text"),
                I18N.get("imageEditorFrame.clearBtn.tooltip"),
                "Slider.trackColor",
                "Component.accentColor");
        JButton savePreset = makeTextBtn(I18N.get("imageEditorFrame.savePreset.text"),
                I18N.get("imageEditorFrame.savePreset.tooltip"),
                "Slider.trackColor",
                "Component.accentColor");
        JButton loadPreset = makeTextBtn(I18N.get("imageEditorFrame.loadPreset.text"),
                I18N.get("imageEditorFrame.loadPreset.tooltip"),
                "Slider.trackColor",
                "Component.accentColor");

        addBtn.addActionListener(e -> showAddActionMenu(addBtn));
        clearBtn.addActionListener(e -> clearAllActions());
        savePreset.addActionListener(e -> ActionPresetManager.savePreset(this, actionCards));
        loadPreset.addActionListener(e -> applyLoadedPreset());

        topBar.add(addBtn);
        topBar.add(clearBtn);
        topBar.add(savePreset);
        topBar.add(loadPreset);


        actionlbl = new JLabel(I18N.get("imageEditorFrame.actionlbl"));
        actionlbl.setFont(UIConfig.FONT_DEFAULT);
        actionlbl.setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 0));
        actionlbl.setOpaque(true);

        actionsContainer = new JPanel();
        actionsContainer.setLayout(new BoxLayout(actionsContainer, BoxLayout.Y_AXIS));

        JScrollPane scroll = new JScrollPane(actionsContainer);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(12);

        JPanel north = new JPanel(new BorderLayout());
        north.add(topBar, BorderLayout.NORTH);
        north.add(actionlbl, BorderLayout.SOUTH);

        panel.add(north, BorderLayout.NORTH);
        panel.add(scroll, BorderLayout.CENTER);
        return panel;
    }

    // ══════════════════════════════════════════════════════════════
    // Navegação
    // ══════════════════════════════════════════════════════════════
    private void navigate(int delta) {
        int next = currentIndex + delta;
        if (next < 0 || next >= imageFiles.size()) return;
        // Sai do modo crop ao trocar de imagem
        if (imagePreviewPanel.isCropMode()) imagePreviewPanel.exitCropMode();
        if (imagePreviewPanel.isBrushMode()) imagePreviewPanel.exitBrushMode();
        if (imagePreviewPanel.isBrushMode()) imagePreviewPanel.exitBrushMode();

        zoomFactor = 1.0;
        showImage(next);
    }

    private void showImage(int index) {
        currentIndex = index;
        counterLabel.setText((index + 1) + " / " + imageFiles.size());
        prevBtn.setEnabled(index > 0);
        nextBtn.setEnabled(index < imageFiles.size() - 1);

        BufferedImage preview = previews.get(index);
        if (preview == null) {
            imagePreviewPanel.setImage(null);
            return;
        }

        SwingUtilities.invokeLater(() -> {
            recalcFitScale(preview);
            updateZoomLabel();
            notifyQualityCards(index);
            requestPreviewRefresh();
        });
    }

    // ── 5. Novo método notifyQualityCards() ──────────────────────────
    /**
     * Ao navegar entre imagens, detecta o formato do arquivo atual
     * e atualiza todos os cards de qualidade presentes na lista,
     * trocando o slider exibido (JPEG ↔ PNG) automaticamente.
     */
    private void notifyQualityCards(int index) {
        File file = imageFiles.get(index);
        for (ActionCardPanel card : actionCards) {
            if (card instanceof QualityActionCardPanel qCard) {
                ImageQualityAction action = (ImageQualityAction) qCard.getAction();
                action.detectFormat(file);
                qCard.updateForFormat(action.getSourceFormat());
            }
        }
    }

    // ══════════════════════════════════════════════════════════════
    // Zoom
    // ══════════════════════════════════════════════════════════════
    private void recalcFitScale(BufferedImage preview) {
        int availW = Math.max(1, imagePreviewPanel.getWidth() - 16);
        int availH = Math.max(1, imagePreviewPanel.getHeight() - 16);
        fitScale = Math.min(
                (double) availW / preview.getWidth(),
                (double) availH / preview.getHeight());
        fitScale = Math.min(fitScale, 1.0);
    }

    private void applyZoom(double delta) {
        zoomFactor = Math.max(ZOOM_MIN, Math.min(ZOOM_MAX, zoomFactor + delta));
        updateZoomLabel();
        // Atualiza apenas o zoom no painel — não precisa re-processar a imagem
        imagePreviewPanel.setZoom(fitScale * zoomFactor);
    }

    private void resetZoom() {
        zoomFactor = 1.0;
        BufferedImage preview = previews.get(currentIndex);
        if (preview != null) recalcFitScale(preview);
        updateZoomLabel();
        imagePreviewPanel.setZoom(fitScale * zoomFactor);
    }

    private void updateZoomLabel() {
        BufferedImage original = images.get(currentIndex);
        BufferedImage preview = previews.get(currentIndex);
        if (original == null || preview == null) return;

        double proxyRatio = (double) preview.getWidth() / original.getWidth();
        double realPercent = fitScale * zoomFactor / proxyRatio * 100;
        zoomLabel.setText(Math.round(realPercent) + "%");
    }

    // ══════════════════════════════════════════════════════════════
    // Preview (refresh assíncrono)
    // ══════════════════════════════════════════════════════════════
    public void requestPreviewRefresh() {
        if (previewWorker != null && !previewWorker.isDone())
            previewWorker.cancel(false);

        BufferedImage preview = previews.get(currentIndex);
        if (preview == null) return;

        previewWorker = new SwingWorker<>() {
            @Override
            protected BufferedImage doInBackground() {
                // Entrega a imagem SEM escalar — o painel aplica o zoom internamente
                return applyEnabledActions(preview);
            }

            @Override
            protected void done() {
                if (isCancelled()) return;
                try {
                    imagePreviewPanel.setImage(get());
                    imagePreviewPanel.setZoom(fitScale * zoomFactor);
                } catch (Exception ignored) {
                }
            }
        };
        previewWorker.execute();
    }

    // ══════════════════════════════════════════════════════════════
    // Pipeline de ações
    // ══════════════════════════════════════════════════════════════
    public BufferedImage applyEnabledActions(BufferedImage src) {
        BufferedImage result = src;
        for (ActionCardPanel card : actionCards) {
            ImageEditAction action = card.getAction();
            if (!action.isEnabled()) continue;
            result = switch (action) {
                case ImageAdjustAction adj -> adj.apply(result);
                case ImageRotateAction r -> r.apply(result);
                case ImageResizeAction s -> s.apply(result);
                case ImageCropAction c -> c.apply(result);
                case ImageSketchAction sk -> sk.apply(result);
                case ImageBrushAction br -> br.apply(result);
                case ImagePaintBrushAction pb -> pb.apply(result);
                case ImageBlurBrushAction bb -> bb.apply(result);
                case ImageQualityAction q -> q.apply(result);
                default -> result;
            };
        }
        return result;
    }

    public List<ImageEditAction> getEnabledActions() {
        return actionCards.stream()
                .map(ActionCardPanel::getAction)
                .filter(ImageEditAction::isEnabled)
                .toList();
    }

    // ══════════════════════════════════════════════════════════════
    // Menu de ações
    // ══════════════════════════════════════════════════════════════
    private void showAddActionMenu(Component anchor) {
        JPopupMenu menu = new JPopupMenu();

        JMenuItem adjustItem = new JMenuItem(I18N.get("imageEditorFrame.adjustItem"));
        adjustItem.setFont(UIConfig.FONT_DEFAULT);
        adjustItem.addActionListener(e -> addAdjustAction());
        menu.add(adjustItem);

        JMenuItem rotateItem = new JMenuItem(I18N.get("imageEditorFrame.rotateItem"));
        rotateItem.setFont(UIConfig.FONT_DEFAULT);
        rotateItem.addActionListener(e -> addImageRotateAction());
        menu.add(rotateItem);

        JMenuItem resizeItem = new JMenuItem(I18N.get("imageEditorFrame.resizeItem"));
        resizeItem.setFont(UIConfig.FONT_DEFAULT);
        resizeItem.addActionListener(e -> addImageResizeAction());
        menu.add(resizeItem);

        JMenuItem cropItem = new JMenuItem(I18N.get("imageEditorFrame.cropItem"));
        cropItem.setFont(UIConfig.FONT_DEFAULT);
        cropItem.addActionListener(e -> addImageCropAction());
        menu.add(cropItem);

        JMenuItem sketchItem = new JMenuItem(I18N.get("imageEditorFrame.sketchItem"));
        sketchItem.setFont(UIConfig.FONT_DEFAULT);
        sketchItem.addActionListener(e -> addImageSketchAction());
        menu.add(sketchItem);

        JMenuItem brushItem = new JMenuItem(I18N.get("imageEditorFrame.brushItem"));
        brushItem.setFont(UIConfig.FONT_DEFAULT);
        brushItem.addActionListener(e -> addImageBrushAction());
        menu.add(brushItem);

        JMenuItem paintBrushItem = new JMenuItem(I18N.get("imageEditorFrame.paintBrushItem"));
        paintBrushItem.setFont(UIConfig.FONT_DEFAULT);
        paintBrushItem.addActionListener(e -> addImagePaintBrushAction());
        menu.add(paintBrushItem);

        JMenuItem blurBrushItem = new JMenuItem(I18N.get("imageEditorFrame.blurBrushItem"));
        blurBrushItem.setFont(UIConfig.FONT_DEFAULT);
        blurBrushItem.addActionListener(e -> addImageBlurBrushAction());
        menu.add(blurBrushItem);


        JMenuItem qualityItem = new JMenuItem(I18N.get("imageEditorFrame.qualityItem"));
        qualityItem.setFont(UIConfig.FONT_DEFAULT);
        qualityItem.addActionListener(e -> addImageQualityAction());
        menu.add(qualityItem);

        menu.addSeparator();

//        JMenuItem sharpItem = new JMenuItem("Nitidez (sharpen)");
//        sharpItem.addActionListener(e -> addAction(new ImageEditAction("Nitidez (sharpen)")));
//        menu.add(sharpItem);
//
//        JMenuItem waterItem = new JMenuItem("Aplicar marca d'água");
//        waterItem.addActionListener(e -> addAction(new ImageEditAction("Aplicar marca d'água")));
//        menu.add(waterItem);

        menu.show(anchor, 0, anchor.getHeight());
    }

    // ══════════════════════════════════════════════════════════════
    // Adicionar ações
    // ══════════════════════════════════════════════════════════════
    private void addAdjustAction() {
        if (actionCards.stream().anyMatch(c -> c.getAction() instanceof ImageAdjustAction)) return;

        ImageAdjustAction action = new ImageAdjustAction();
        AdjustActionCardPanel card = new AdjustActionCardPanel(action, this, this::removeAction);
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setOnToggle(this::requestPreviewRefresh);
        registerCard(card);
    }

    private void addImageRotateAction() {
        if (actionCards.stream().anyMatch(c -> c.getAction() instanceof ImageRotateAction)) return;

        ImageRotateAction action = new ImageRotateAction();
        RotateActionCardPanel card = new RotateActionCardPanel(action, this, this::removeAction);
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setOnToggle(this::requestPreviewRefresh);
        registerCard(card);
    }

    private void addImageResizeAction() {
        if (actionCards.stream().anyMatch(c -> c.getAction() instanceof ImageResizeAction)) return;

        ImageResizeAction action = new ImageResizeAction();
        ResizeActionCardPanel card = new ResizeActionCardPanel(action, this, this::removeAction);
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setOnToggle(this::requestPreviewRefresh);
        registerCard(card);
    }

    private void addImageCropAction() {
        if (actionCards.stream().anyMatch(c -> c.getAction() instanceof ImageCropAction)) return;

        ImageCropAction action = new ImageCropAction();
        CropActionCardPanel card = new CropActionCardPanel(action, this, this::removeAction);
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setOnToggle(this::requestPreviewRefresh);

        card.setCropModeCallback(cropAction -> {
            double aspect = cropAction.getAspectPreset().ratio();  // 0 = livre
            imagePreviewPanel.enterCropMode(aspect, (x, y, w, h) -> {
                // x,y,w,h estão em coords da imagem escalada exibida pelo painel;
                // precisamos converter de volta para coords do proxy original.
                BufferedImage displayed = imagePreviewPanel.getSourceImage();
                BufferedImage proxy = previews.get(currentIndex);
                if (displayed == null || proxy == null) return;

                double scaleX = (double) proxy.getWidth() / displayed.getWidth();
                double scaleY = (double) proxy.getHeight() / displayed.getHeight();

                int px = (int) Math.round(x * scaleX);
                int py = (int) Math.round(y * scaleY);
                int pw = (int) Math.round(w * scaleX);
                int ph = (int) Math.round(h * scaleY);

                card.applyRegionFromPixels(px, py, pw, ph,
                        proxy.getWidth(), proxy.getHeight());
            });
        });

        registerCard(card);
    }

    private void addImageSketchAction() {
        if (actionCards.stream().anyMatch(c -> c.getAction() instanceof ImageSketchAction)) return;
        ImageSketchAction action = new ImageSketchAction();
        ImageSketchPanel card = new ImageSketchPanel(action, this, this::removeAction);
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setOnToggle(this::requestPreviewRefresh);
        registerCard(card);
    }


    private void addImageBrushAction() {
        // Permite múltiplas instâncias (cada uma com sua máscara independente)
        ImageBrushAction action = new ImageBrushAction();
        BrushActionCardPanel card = new BrushActionCardPanel(action, this, this::removeAction);
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setOnToggle(this::requestPreviewRefresh);
        registerCard(card);
    }


    private void addImagePaintBrushAction() {
        ImagePaintBrushAction action = new ImagePaintBrushAction();
        PaintBrushActionCardPanel card = new PaintBrushActionCardPanel(
                action, this, this::removeAction);
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setOnToggle(this::requestPreviewRefresh);
        registerCard(card);
    }

    private void addImageBlurBrushAction() {
        ImageBlurBrushAction action = new ImageBlurBrushAction();
        BlurBrushActionCardPanel card = new BlurBrushActionCardPanel(
                action, this, this::removeAction);
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setOnToggle(this::requestPreviewRefresh);
        registerCard(card);
    }

//    private void addImageQualityAction() {
//        // Só uma instância faz sentido — duas compressões em série
//        // degradariam a imagem de forma não intuitiva para o usuário
//        if (actionCards.stream().anyMatch(c -> c.getAction() instanceof ImageQualityAction)) return;
//
//        ImageQualityAction action = new ImageQualityAction();
//        QualityActionCardPanel card = new QualityActionCardPanel(
//                action, this, this::removeAction);
//        card.setAlignmentX(Component.LEFT_ALIGNMENT);
//        card.setOnToggle(this::requestPreviewRefresh);
//        registerCard(card);
//    }


    // ── 1. addImageQualityAction() ────────────────────────────────────
    private void addImageQualityAction() {
        if (actionCards.stream().anyMatch(c -> c.getAction() instanceof ImageQualityAction)) return;

        ImageQualityAction     action = new ImageQualityAction();
        QualityActionCardPanel card   = new QualityActionCardPanel(
                action, this, this::removeAction);
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setOnToggle(this::requestPreviewRefresh);

        // Detecta o formato da imagem atual logo ao adicionar
        action.detectFormat(imageFiles.get(currentIndex));
        card.updateForFormat(action.getSourceFormat());

        registerCard(card);
    }

    /**
     * Adiciona um card genérico (ações dummy / futuras).
     */
//    private void addAction(ImageEditAction action) {
//        ActionCardPanel card = new ActionCardPanel(action, this::removeAction);
//        card.setAlignmentX(Component.LEFT_ALIGNMENT);
//        registerCard(card);
//    }

    /**
     * Ponto único de registro: adiciona à lista, ao container e ao layout.
     */
    private void registerCard(ActionCardPanel card) {
        actionCards.add(card);
        actionsContainer.add(card);
        actionsContainer.add(Box.createVerticalStrut(6));
        actionsContainer.revalidate();
        actionsContainer.repaint();
        requestPreviewRefresh();
    }

    private void removeAction(ActionCardPanel card) {


        if (card.getAction() instanceof ImageBrushAction
                && imagePreviewPanel.isBrushMode())
            imagePreviewPanel.exitBrushMode();

        // Sai do modo crop se o card removido for de crop
        if (card.getAction() instanceof ImageCropAction && imagePreviewPanel.isCropMode())
            imagePreviewPanel.exitCropMode();

        if (card.getAction() instanceof ImagePaintBrushAction
                && imagePreviewPanel.isBrushMode())
            imagePreviewPanel.exitBrushMode();

        if (card.getAction() instanceof ImageBlurBrushAction
                && imagePreviewPanel.isBrushMode())
            imagePreviewPanel.exitBrushMode();

        actionCards.remove(card);
        Component[] comps = actionsContainer.getComponents();
        for (int i = 0; i < comps.length; i++) {
            if (comps[i] == card) {
                actionsContainer.remove(i);
                if (i < actionsContainer.getComponentCount())
                    actionsContainer.remove(i);   // strut
                break;
            }
        }
        actionsContainer.revalidate();
        actionsContainer.repaint();
        requestPreviewRefresh();

        if (actionCards.isEmpty()) {
            actionlbl.setText(I18N.get("imageEditorFrame.actionlbl"));
        }
    }

    private void clearAllActions() {
        if (actionCards.isEmpty()) return;
        int opt = JOptionPane.showConfirmDialog(this,
                I18N.get("imageEditorFrame.clearAllActions.showConfirmDialog.text"), I18N.get("imageEditorFrame.clearAllActions.showConfirmDialog.title"),
                JOptionPane.YES_NO_OPTION);
        if (opt != JOptionPane.YES_OPTION) return;

        if (imagePreviewPanel.isCropMode()) imagePreviewPanel.exitCropMode();
        actionCards.clear();
        actionsContainer.removeAll();
        actionsContainer.revalidate();
        actionsContainer.repaint();
        actionlbl.setText(I18N.get("imageEditorFrame.actionlbl"));
        requestPreviewRefresh();
    }

    // ══════════════════════════════════════════════════════════════
    // Salvar
    // ══════════════════════════════════════════════════════════════
    private void saveAllImages2() {
        saveManager.saveAll(images, imageFiles, this::applyEnabledActions, this::onSaveDone);
        editActionPerformed = true;
    }

    private void saveAllImagesAs2() {
        saveManager.saveAllAs(images, imageFiles,
                imageFiles.get(0).getParentFile(),
                this::applyEnabledActions, this::onSaveDone);
        editActionPerformed = true;
    }

    private void onSaveDone(List<File> savedFiles) {
        savedFiles.forEach(this::markAsEdited);
    }

    public void markAsEdited(File file) {
        if (file != null) editedFiles.add(file);
    }

    // ══════════════════════════════════════════════════════════════
    // Cache de thumbnails
    // ══════════════════════════════════════════════════════════════
    private void invalidateEditedThumbs() {
        if (editedFiles.isEmpty()) return;
        for (File f : editedFiles) {
            String absPath = f.getAbsolutePath();
            FileItemPanel.ICON_CACHE.keySet().removeIf(key -> key.contains(absPath));
            FileItemPanel.getThumbnailCacheManager()
                    .removeCachedThumbnail(f, FileItemPanel.ICON_CACHE.size());
        }
        if (resultsPanel != null)
            SwingUtilities.invokeLater(resultsPanel::refresh);
    }

    // ══════════════════════════════════════════════════════════════
    // Helpers de estilo
    // ══════════════════════════════════════════════════════════════
    private JButton makeIconBtn(String icon) {
        JButton btn = new JButton(icon);
        btn.setPreferredSize(new Dimension(30, 28));
        btn.setFont(UIConfig.FONT_DEFAULT_LARGE);
        btn.putClientProperty("JButton.borderColor", UIConfig.sliderTrackColor());
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return btn;
    }

    private JButton makeTextBtn(String text) {
        JButton btn = new JButton(text);
        btn.setFont(UIConfig.FONT_DEFAULT);
        btn.putClientProperty("JButton.borderColor", UIConfig.sliderTrackColor());
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return btn;
    }

    private JButton makeTextBtn(String text, String toolTipText, String borderColor, String borderHoverColor) {
        Map<String, Object> estiloBotao = Map.of(
                "borderWidth", 2,
                "borderColor", UIManager.getColor(borderColor), // Cor normal
                "hoverBorderColor", UIManager.getColor(borderHoverColor), // Cor ao passar o mouse
                "focusedBorderColor", UIManager.getColor("Slider.trackColor") // Cor se focado (opcional)
        );
        JButton btn = new JButton(text);
        btn.setFont(UIConfig.FONT_DEFAULT_BOLD);
        btn.putClientProperty(FlatClientProperties.STYLE, estiloBotao);
        btn.setToolTipText(toolTipText);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return btn;
    }

    /**
     * Carrega um preset do disco e reconstrói os cards na interface,
     * substituindo os que existem atualmente.
     */
    private void applyLoadedPreset() {
        List<ImageEditAction> loaded = ActionPresetManager.loadPreset(this);
        if (loaded == null || loaded.isEmpty()) return;

        // Pergunta se deve substituir ou somar às actions existentes
        int opt = JOptionPane.YES_OPTION;
        if (!actionCards.isEmpty()) {
            opt = JOptionPane.showConfirmDialog(this,
                    I18N.get("imageEditorFrame.applyLoadedPreset.showConfirmDialog.text1") +
                            I18N.get("imageEditorFrame.applyLoadedPreset.showConfirmDialog.text2"),
                    I18N.get("imageEditorFrame.applyLoadedPreset.showConfirmDialog.title"),
                    JOptionPane.YES_NO_CANCEL_OPTION);
            if (opt == JOptionPane.CANCEL_OPTION) return;
        }

        if (opt == JOptionPane.YES_OPTION) {
            // Limpa sem perguntar (já perguntamos acima)
            if (imagePreviewPanel.isCropMode()) imagePreviewPanel.exitCropMode();
            actionCards.clear();
            actionsContainer.removeAll();
        }

        // Recria cada card a partir da action desserializada
        for (ImageEditAction action : loaded) {
            switch (action) {
                case ImageAdjustAction a -> {
                    AdjustActionCardPanel card = new AdjustActionCardPanel(a, this, this::removeAction);
                    card.setAlignmentX(Component.LEFT_ALIGNMENT);
                    card.setOnToggle(this::requestPreviewRefresh);
                    registerCard(card);
                }
                case ImageRotateAction r -> {
                    RotateActionCardPanel card = new RotateActionCardPanel(r, this, this::removeAction);
                    card.setAlignmentX(Component.LEFT_ALIGNMENT);
                    card.setOnToggle(this::requestPreviewRefresh);
                    registerCard(card);
                }
                case ImageResizeAction s -> {
                    ResizeActionCardPanel card = new ResizeActionCardPanel(s, this, this::removeAction);
                    card.setAlignmentX(Component.LEFT_ALIGNMENT);
                    card.setOnToggle(this::requestPreviewRefresh);
                    registerCard(card);
                }
                case ImageCropAction c -> {
                    CropActionCardPanel card = new CropActionCardPanel(c, this, this::removeAction);
                    card.setAlignmentX(Component.LEFT_ALIGNMENT);
                    card.setOnToggle(this::requestPreviewRefresh);
                    card.setCropModeCallback(cropAction -> {
                        double aspect = cropAction.getAspectPreset().ratio();
                        imagePreviewPanel.enterCropMode(aspect, (x, y, w, h) -> {
                            BufferedImage displayed = imagePreviewPanel.getSourceImage();
                            BufferedImage proxy = previews.get(currentIndex);
                            if (displayed == null || proxy == null) return;
                            double scaleX = (double) proxy.getWidth() / displayed.getWidth();
                            double scaleY = (double) proxy.getHeight() / displayed.getHeight();
                            card.applyRegionFromPixels(
                                    (int) Math.round(x * scaleX), (int) Math.round(y * scaleY),
                                    (int) Math.round(w * scaleX), (int) Math.round(h * scaleY),
                                    proxy.getWidth(), proxy.getHeight());
                        });
                    });
                    registerCard(card);
                }
                case ImageSketchAction sk -> {
                    ImageSketchPanel card = new ImageSketchPanel(sk, this, this::removeAction);
                    card.setAlignmentX(Component.LEFT_ALIGNMENT);
                    card.setOnToggle(this::requestPreviewRefresh);
                    registerCard(card);
                }
                case ImageBrushAction br -> {
                    BrushActionCardPanel card = new BrushActionCardPanel(br, this, this::removeAction);
                    card.setAlignmentX(Component.LEFT_ALIGNMENT);
                    card.setOnToggle(this::requestPreviewRefresh);
                    registerCard(card);
                }

                case ImagePaintBrushAction pb -> {
                    PaintBrushActionCardPanel card = new PaintBrushActionCardPanel(
                            pb, this, this::removeAction);
                    card.setAlignmentX(Component.LEFT_ALIGNMENT);
                    card.setOnToggle(this::requestPreviewRefresh);
                    registerCard(card);
                }
                case ImageBlurBrushAction bb -> {
                    BlurBrushActionCardPanel card = new BlurBrushActionCardPanel(
                            bb, this, this::removeAction);
                    card.setAlignmentX(Component.LEFT_ALIGNMENT);
                    card.setOnToggle(this::requestPreviewRefresh);
                    registerCard(card);
                }
//                case ImageQualityAction q -> {
//                    QualityActionCardPanel card = new QualityActionCardPanel(
//                            q, this, this::removeAction);
//                    card.setAlignmentX(Component.LEFT_ALIGNMENT);
//                    card.setOnToggle(this::requestPreviewRefresh);
//                    registerCard(card);
//                }

                case ImageQualityAction q -> {
                    QualityActionCardPanel card = new QualityActionCardPanel(
                            q, this, this::removeAction);
                    card.setAlignmentX(Component.LEFT_ALIGNMENT);
                    card.setOnToggle(this::requestPreviewRefresh);
                    // Detecta o formato da imagem atual ao recarregar o preset
                    q.detectFormat(imageFiles.get(currentIndex));
                    card.updateForFormat(q.getSourceFormat());
                    registerCard(card);
                }


                default -> { /* tipo desconhecido — ignora */ }
            }
        }
        actionlbl.setText(I18N.get("imageEditorFrame..actionlbl.withActions") + actionPresetManager.getFile().getName());
        requestPreviewRefresh();

    }


    public BufferedImage getPreviewProxy() {
        BufferedImage proxy = previews.get(currentIndex);
        if (proxy == null) return null;

        // Aplica só as actions que NÃO são brush (rápido, sem masks grandes)
        BufferedImage result = proxy;
        for (ActionCardPanel card : actionCards) {
            ImageEditAction action = card.getAction();
            if (!action.isEnabled()) continue;
            if (action instanceof ImageBrushAction) continue;  // pula
            if (action instanceof ImagePaintBrushAction) continue;  // pula
            if (action instanceof ImageBlurBrushAction) continue;
            result = switch (action) {
                case ImageAdjustAction a -> a.apply(result);
                case ImageRotateAction r -> r.apply(result);
                case ImageResizeAction s -> s.apply(result);
                case ImageCropAction c -> c.apply(result);
                default -> result;
            };
        }
        return result;
    }

    @Override
    public void onLanguageChanged(Locale newLocale) {

    }
}
