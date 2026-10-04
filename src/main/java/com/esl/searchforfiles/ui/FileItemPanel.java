package com.esl.searchforfiles.ui;

import com.esl.searchforfiles.Video.VideoThumbnail;
import com.esl.searchforfiles.actions.compressFile.CompressModeManager;
import com.esl.searchforfiles.actions.fileTransfer.*;
import com.esl.searchforfiles.actions.imageEditor.EditModeManager;
import com.esl.searchforfiles.actions.renameFile.RenameMode;
import com.esl.searchforfiles.actions.renameFile.RenameModeManager;
import com.esl.searchforfiles.actions.videoConverter.VideoConverterModeManager;
import com.esl.searchforfiles.cache.thumbnail.ThumbnailCacheManager;
import com.esl.searchforfiles.configuration.UIConfig;
import com.esl.searchforfiles.model.FileInfo;
import com.esl.searchforfiles.model.FileType;
import com.esl.searchforfiles.service.IconService;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.rendering.PDFRenderer;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.swing.*;
import javax.swing.filechooser.FileSystemView;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static com.esl.searchforfiles.ui.AnimatedGifThumb.isAnimatedGif;

/**
 * Menu de contexto (botão direito) para arquivos
 * ATUALIZADO: Inclui opção para gerenciar cache se for vídeo
 */
public class FileItemPanel extends JPanel {

    public static final Map<String, ImageIcon> ICON_CACHE = new ConcurrentHashMap<>();
    // No topo da classe
    private static final ThumbnailCacheManager THUMBNAIL_CACHE = new ThumbnailCacheManager();
    private static final ExecutorService THUMBNAIL_EXECUTOR = Executors.newFixedThreadPool(2);
    // Campo estático — compartilhado entre todas as instâncias
    private static final Map<String, List<WeakReference<JLabel>>> PENDING_TARGETS
            = new ConcurrentHashMap<>();

    private static final Set<String> IMAGE_EXTS = new HashSet<>(Arrays.asList(
            "jpg", "jpeg", "png", "gif", "bmp", "webp", "tif", "tiff",
            "heic", "heif", "svg", "raw", "arw", "cr2", "nef"
    ));
    private static final Set<String> VIDEO_EXTS = new HashSet<>(Arrays.asList(
            "mp4", "m4v", "mov", "avi", "mkv", "webm", "flv", "wmv", "mpeg", "mpg"
    ));
    private static final Color BG_TRANSFER_SELECTED = new Color(33, 150, 243, 80);   // azul
    private static final Color BG_EDIT_SELECTED = new Color(60, 180, 60, 80);   // verde
    private static final Color BG_RENAME_SELECTED = new Color(200, 120, 20, 80);   // laranja
    private static boolean showRatingOverlay = true; // NOVO — controlado pelo menu de contexto
    private static boolean showExtensionFileOverlay = true; // NOVO — controlado pelo menu de contexto
    private static boolean showAnimatedGif = true; // NOVO — controlado pelo menu de contexto
    private final File originalFile;  // Arquivo original (.lnk ou não)
    private final FileInfo fileInfo;
    private final ThumbnailCacheManager cacheManager;
    private final ResultsPanel resultsPanel;
    private final int thumbSize;
    SelectionCheckbox selectionCheckbox;
    SelectionCheckbox editSelectionCheckbox;   // package-private para acesso da toolbar
    SelectionCheckbox renameSelectionCheckbox; // package-private
    SelectionCheckbox compressSelectionCheckbox;
    SelectionCheckbox videoConverterSelectionCheckbox;
    // Cores para estados
    private Color normalColor;
    private Color hoverColor;
    private Color borderColor;
    private File displayFile;
    private ResultsPanel.FileItemClickListener clickListener;
    private RatingOverlay ratingOverlay; // NOVO
    private boolean selected = false;
    private TypeOverlay typeOverlay; // NOVO
    private DragAction dragAction;
    private AnimatedGifThumb animatedGifThumb;
    private JComponent iconSlot;
    private TransferService transferService;
    private EditModeManager editModeManager;   // renomeie o campo de transferência se necessário
    private RenameModeManager renameModeManager;
    private CompressModeManager compressModeManager;
    private VideoConverterModeManager videoConverterModeManager;

    public FileItemPanel(File file, FileInfo fileInfo, int width, int height, int thumbSize, ResultsPanel resultsPanel) {

        this.originalFile = file;
        this.resultsPanel = resultsPanel;
        this.thumbSize = thumbSize;
        // VALIDAÇÃO CRÍTICA: Verifica se file não é null
        if (file == null) {
            throw new IllegalArgumentException("File não pode ser null!");
        }
        resultsPanel.getFileExplorerSwing().getFavoritesService().addListener(() ->
                SwingUtilities.invokeLater(this::refreshFavoriteIcon));

        // Resolve atalho automaticamente
        if (SimpleLinkResolver.isShortcut(file)) {
            File target = SimpleLinkResolver.resolveShortcut(file);
            this.displayFile = (target != null && target.exists()) ? target : file;
            if (target != null) {
                resultsPanel.getFileExplorerSwing().getBottomIndicatorPanel().showSyncIndicator("Localizando Atalhos...");
                System.out.println("📎 " + file.getName() + " ➜ " + target.getName());
            }
        } else {
            this.displayFile = file;
        }
        this.fileInfo = fileInfo;
        this.cacheManager = FileItemPanel.getThumbnailCacheManager();

        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));

        refreshColors();
        setBackground(normalColor);

        setAlignmentX(Component.CENTER_ALIGNMENT);
        setShowRatingOverlay(resultsPanel.getFileExplorerSwing().getConfigManager().getSavedShowStarRating());
        setShowExtensionFileOverlay(resultsPanel.getFileExplorerSwing().getConfigManager().getSavedShowTypeFile());

        animatedGifThumb = new AnimatedGifThumb(this);
        AnimatedGifThumb.setShowAnimatedGif(resultsPanel.getFileExplorerSwing().getConfigManager().getSavedShowAnimatedGif());

        // Ícone / Miniatura
        JComponent iconLabel = createIconLabel();  // JComponent em vez de JLabel
        this.iconSlot = iconLabel;
        iconLabel.setAlignmentX(Component.CENTER_ALIGNMENT);  // mantém — é método de JComponent

        // setHorizontalAlignment não existe em JComponent — trate por tipo:
        if (iconLabel instanceof JLabel lbl) {
            lbl.setHorizontalAlignment(SwingConstants.CENTER);
        } else {
            // JLayeredPane: centraliza o conteúdo via alinhamento do próprio label interno,
            // que já foi definido com CENTER dentro de createIconLabel()
            iconLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
        }

        // Nome do arquivo
        JLabel nameLabel = new JLabel(shortName(file.getName(), 30));
        nameLabel.setFont(UIConfig.FONT_SMALL);
        nameLabel.setHorizontalAlignment(SwingConstants.CENTER);
        nameLabel.setAlignmentX(Component.CENTER_ALIGNMENT);

        // Tooltip
        setToolTipText(createTooltip());

        // Layout
        add(Box.createVerticalGlue());
        add(iconLabel);
        add(Box.createVerticalStrut(5));
        add(nameLabel);
        add(Box.createVerticalGlue());

        // Mouse listeners
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && clickListener != null) {
                    clickListener.onFileDoubleClick(file);
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (e.isPopupTrigger() && clickListener != null) {
                    clickListener.onFileRightClick(
                            file, fileInfo,
                            FileItemPanel.this, e.getX(), e.getY(),
                            FileItemPanel.this); // NOVO — passa a si mesmo
                }
            }

            @Override
            public void mousePressed(MouseEvent e) {
                if (e.isPopupTrigger() && clickListener != null) {
                    clickListener.onFileRightClick(
                            file, fileInfo,
                            FileItemPanel.this, e.getX(), e.getY(),
                            FileItemPanel.this); // NOVO
                }
            }

        });
        // Drag & Drop — só pastas podem ser arrastadas para os favoritos
        // arquivos comuns também podem ser arrastados (para uso futuro)
        setTransferHandler(new FileTransferHandler());

        dragAction = new DragAction(() -> displayFile, this, null);

        // Atualiza quando o tema mudar
        resultsPanel.getFileExplorerSwing().getThemeManager().addThemeChangeListener(() ->
                SwingUtilities.invokeLater(() -> {
                    refreshColors();
                    updateVisual(); // reaplica o estado visual atual com as novas cores
                })
        );
        setFocusable(true);

        this.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
            }
        });
    }

    public static boolean isShowRatingOverlay() {
        return showRatingOverlay;
    }

    public static void setShowRatingOverlay(boolean v) {
        showRatingOverlay = v;
    }

    public static boolean isShowExtensionFileOverlay() {
        return showExtensionFileOverlay;
    }

    /**
     * Recria o ícone deste item quando o estado de favorito muda,
     * refletindo a troca entre pasta normal e pasta favorita.
     */
    public void refreshFavoriteIcon() {
        if (!displayFile.isDirectory()) return; // só pastas podem ser favoritas

        SwingUtilities.invokeLater(() -> {
            JComponent newIcon = createIconLabel(); // já relê o estado atual de isFavorite()

            int idx = -1;
            for (int i = 0; i < getComponentCount(); i++) {
                if (getComponent(i) == iconSlot) {
                    idx = i;
                    break;
                }
            }
            if (idx < 0) return;

            remove(iconSlot);
            add(newIcon, idx);
            newIcon.setAlignmentX(Component.CENTER_ALIGNMENT);
            iconSlot = newIcon;

            revalidate();
            repaint();
        });
    }

    public static void setShowExtensionFileOverlay(boolean showExtensionFileOverlay) {
        FileItemPanel.showExtensionFileOverlay = showExtensionFileOverlay;
    }

    /**
     * Registra um JLabel para receber o ícone quando o worker terminar.
     * Usa WeakReference para não impedir o GC de coletar labels descartados.
     */
    private static void registerPendingTarget(String key, JLabel target) {
        PENDING_TARGETS
                .computeIfAbsent(key, k -> Collections.synchronizedList(new ArrayList<>()))
                .add(new WeakReference<>(target));
    }

    /**
     * Entrega o ícone a todos os JLabels pendentes para a key informada
     * e limpa a lista. Deve ser chamado na EDT.
     */
    private static void flushPendingTargets(String key, ImageIcon icon) {
        List<WeakReference<JLabel>> refs = PENDING_TARGETS.remove(key);
        if (refs == null) return;

        for (WeakReference<JLabel> ref : refs) {
            JLabel lbl = ref.get();
            if (lbl != null) {           // null = label já foi coletado pelo GC
                lbl.setIcon(icon);
                lbl.revalidate();
                lbl.repaint();
            }
        }
    }

    // Utilitário auxiliar (se não existir em outro lugar)
    public static String getExtension(File file) {
        String name = file.getName();
        int dot = name.lastIndexOf('.');
        return (dot >= 0 && dot < name.length() - 1)
                ? name.substring(dot + 1).toLowerCase()
                : "";
    }

    private static String getMimeType(File file) {
        try {
            String type = java.nio.file.Files.probeContentType(file.toPath());
            if (type != null) {
                return type.toLowerCase(Locale.ROOT);
            }
        } catch (Exception ignored) {
        }

        // fallback para caso MIME retorne null
        String ext = getExtension(file);
        switch (ext) {
            case "jpg":
            case "jpeg":
            case "png":
            case "gif":
            case "bmp":
            case "tif":
            case "tiff":
            case "webp":
            case "heic":
            case "heif":
            case "svg":
                return "image/" + ext;

            case "mp4":
            case "m4v":
            case "mov":
            case "avi":
            case "mkv":
            case "flv":
            case "wmv":
            case "webm":
                return "video/" + ext;

            case "pdf":
                return "application/pdf";
        }

        return "application/octet-stream"; // genérico
    }

// ==============================================================
// NOVO MÉTODO: Atualiza ícone do label
// ==============================================================

    private static boolean isImage(File file) {
        String mime = getMimeType(file);
        if (mime.startsWith("image/")) return true;

        String ext = getExtension(file);
        return IMAGE_EXTS.contains(ext);
    }

    private static boolean isVideo(File file) {
        String mime = getMimeType(file);
        if (mime.startsWith("video/")) return true;

        String ext = getExtension(file);
        return VIDEO_EXTS.contains(ext);
    }

    private static boolean isPdf(File file) {
        String mime = getMimeType(file);
        if (mime.equals("application/pdf")) return true;

        return getExtension(file).equals("pdf");
    }

    /**
     * Limpa thumbnails mais antigos que X dias
     */
    public static void clearOldThumbnails(int daysOld) {
        THUMBNAIL_CACHE.clearOldThumbnails(daysOld);
    }

    /**
     * Método para ser chamado ao fechar a aplicação
     */
    public static void shutdown() {
        THUMBNAIL_EXECUTOR.shutdown();
        try {
            if (!THUMBNAIL_EXECUTOR.awaitTermination(5, TimeUnit.SECONDS)) {
                THUMBNAIL_EXECUTOR.shutdownNow();
            }
        } catch (InterruptedException e) {
            THUMBNAIL_EXECUTOR.shutdownNow();
            Thread.currentThread().interrupt();
        }

    }

    /**
     * Retorna o gerenciador de cache (para uso externo)
     */
    public static ThumbnailCacheManager getThumbnailCacheManager() {
        return THUMBNAIL_CACHE;
    }

    private boolean isAnyCheckboxSelected() {
        return (selectionCheckbox != null && selectionCheckbox.isSelected())
                || (editSelectionCheckbox != null && editSelectionCheckbox.isSelected())
                || (renameSelectionCheckbox != null && renameSelectionCheckbox.isSelected())
                || (compressSelectionCheckbox != null && compressSelectionCheckbox.isSelected())
                || (videoConverterSelectionCheckbox != null && videoConverterSelectionCheckbox.isSelected());
    }

    private void refreshColors() {

        if (UIManager.getBoolean("laf.dark")) {
            normalColor = UIConfig.DARK_HOVER_COLOR;
            hoverColor = UIConfig.sliderTrackColor();
        } else {
            normalColor = UIConfig.sliderTrackColor();
            hoverColor = UIConfig.LIGHT_HOVER_COLOR;
        }

        // borderColor geralmente pode vir direto do tema
        borderColor = Optional.ofNullable(UIConfig.accent())
                .orElse(UIConfig.SELECTED_BORDER);
    }

    public File getDisplayFile() {
        return displayFile;
    }

    public boolean isSelected() {
        return selected;
    }

    // ── Métodos de seleção ────────────────────────────────────────────
    public void setSelected(boolean selected) {
        this.selected = selected;
        updateVisual();
    }

    private void updateVisual() {
        if (selected) {
            setBackground(UIConfig.SELECTED_COLOR);
            setBorder(BorderFactory.createLineBorder(UIConfig.SELECTED_BORDER, 2));
        } else if (isAnyCheckboxSelected()) {   // ← adiciona aqui
            updateModeBackground();
            setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
        } else {
            setBackground(normalColor);
            setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
        }


        // NOVO: repinta o próprio componente e pede ao pai
        // que limpe a área ao redor (onde a borda antiga ficava)
        repaint();
        Container parent = getParent();
        if (parent != null) {
            // Invalida a região do pai que cobre este componente
            // incluindo 2px extras para cobrir a borda anterior
            parent.repaint(
                    getX() - 2,
                    getY() - 2,
                    getWidth() + 4,
                    getHeight() + 4
            );
        }
    }

    /**
     * fitInsideSquare() — sem alteração, agora recebe imagem já proporcional
     * e só centraliza no canvas quadrado do card.
     */
    private BufferedImage fitInsideSquare(BufferedImage src, int boxSize) {
        if (src == null) return null;

        int srcW = src.getWidth();
        int srcH = src.getHeight();

        // A imagem já vem proporcional — só recalcula caso o boxSize seja diferente
        double scale = Math.min((double) boxSize / srcW, (double) boxSize / srcH);
        int dstW = Math.max(1, (int) (srcW * scale));
        int dstH = Math.max(1, (int) (srcH * scale));

        // Canvas quadrado transparente
        BufferedImage canvas = new BufferedImage(boxSize, boxSize, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = canvas.createGraphics();
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                RenderingHints.VALUE_ANTIALIAS_ON);

        // Centraliza
        int offsetX = (boxSize - dstW) / 2;
        int offsetY = (boxSize - dstH) / 2;
        g2.drawImage(src, offsetX, offsetY, dstW, dstH, null);
        g2.dispose();

        return canvas;
    }

    /**
     * Versão para ícone do sistema (já é Icon, não BufferedImage).
     * Centraliza no espaço sem esticar.
     */
    private ImageIcon fitIconInsideSquare(Icon icon, int boxSize) {
        if (icon == null) return null;

        int iw = icon.getIconWidth();
        int ih = icon.getIconHeight();

        BufferedImage canvas = new BufferedImage(boxSize, boxSize, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = canvas.createGraphics();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        // Escala mantendo proporção
        double scale = Math.min((double) boxSize / iw, (double) boxSize / ih);
        int dstW = Math.max(1, (int) (iw * scale));
        int dstH = Math.max(1, (int) (ih * scale));
        int ox = (boxSize - dstW) / 2;
        int oy = (boxSize - dstH) / 2;

        // Desenha o ícone escalado e centralizado
        Image scaled = ((ImageIcon) resizeIcon(icon, Math.max(dstW, dstH))).getImage();
        g2.drawImage(scaled, ox, oy, dstW, dstH, null);
        g2.dispose();

        return new ImageIcon(canvas);
    }

    private JComponent createIconLabel() {
        int boxSize = this.thumbSize;
        File fileToDisplay = this.displayFile;   // já resolvido no construtor (destino real)

        // ── Detecta atalho pelo arquivo ORIGINAL, não pelo displayFile ──
        // originalFile é o .lnk; displayFile já é o destino
        boolean isShortcut = SimpleLinkResolver.isShortcut(this.originalFile);

        // ── VERIFICAÇÃO DE EXISTÊNCIA ──
        boolean exists = SimpleLinkResolver.isValid(this.originalFile);

        // Extensão e tipo vêm do DESTINO (displayFile)
        String ext;
        FileType fileType;
        if (isShortcut) {
            if (fileToDisplay.isDirectory()) {
                ext = "folder";
                fileType = FileType.FOLDER;
            } else {
                ext = getExtension(fileToDisplay);
                fileType = FileType.fromExtension(ext);
            }
        } else {
            ext = fileInfo.getExtension();
            fileType = fileInfo.getFileType();
        }
        // NOVO: checagem de favorito centralizada, cobre atalho-para-pasta e pasta normal
        if (fileToDisplay.isDirectory()) {
            boolean isFavorite = resultsPanel.getFileExplorerSwing().getFavoritesService()
                    .isFavorite(fileToDisplay.getAbsolutePath());
            if (isFavorite) {
                ext = "favorite_folder";
            }
        }

        // ── Ícone principal (do destino) ──────────────────────────────
        JLabel iconLabel = new JLabel();
        iconLabel.setHorizontalAlignment(SwingConstants.CENTER);
        iconLabel.setVerticalAlignment(SwingConstants.CENTER);
        iconLabel.setPreferredSize(new Dimension(boxSize, boxSize));


        boolean hasTypeOvl = TypeOverlay.hasOverlay(ext, fileType);


        if (IconService.hasCustomIcon(ext, fileType)) {
            loadCustomIcon(ext, fileType, boxSize, iconLabel);
        } else if (AnimatedGifThumb.isShowAnimatedGif() && isAnimatedGif(fileToDisplay)) {
            JLabel gifLabel = animatedGifThumb.createGifLabel(boxSize);
            animatedGifThumb.loadAnimatedGif(fileToDisplay, boxSize, gifLabel);

            JLayeredPane gifPane = animatedGifThumb.createGifLayeredPane(boxSize);
            gifLabel.setBounds(0, 0, boxSize, boxSize);
            gifPane.add(gifLabel, JLayeredPane.DEFAULT_LAYER);

            if (isShortcut) {
                ShortcutOverlay shortcutOverlay = new ShortcutOverlay(); // renomeado por clareza
                shortcutOverlay.setBounds(0, 0, boxSize, boxSize);
                gifPane.add(shortcutOverlay, JLayeredPane.MODAL_LAYER);
            }
            if (hasTypeOvl) {
                typeOverlay = new TypeOverlay(ext, fileType);   // CORRIGIDO: campo, não local
                typeOverlay.setBounds(0, 0, boxSize, boxSize);
                typeOverlay.setVisible(showExtensionFileOverlay);
                gifPane.add(typeOverlay, JLayeredPane.MODAL_LAYER);
            }
            ratingOverlay = new RatingOverlay(fileInfo.getRating());
            ratingOverlay.setBounds(0, 0, boxSize, boxSize);
            ratingOverlay.setVisible(showRatingOverlay && fileInfo.getRating() > 0);
            gifPane.add(ratingOverlay, JLayeredPane.MODAL_LAYER);

            return gifPane;
        }else if (isImage(fileToDisplay)) {
            loadThumbnailFit(fileToDisplay, boxSize, iconLabel);
        } else if (isVideo(fileToDisplay) ) {
            loadVideoThumbnailFit(fileToDisplay, boxSize, iconLabel);
        } else if (isPdf(fileToDisplay)) {
            loadPdfThumbnailFit(fileToDisplay, boxSize, iconLabel);
        } else {

            Icon sys;
            if (isShortcut && !exists) {
                sys = IconService.getIconDefault("file_not_found", 512);
            } else {
                sys = FileSystemView.getFileSystemView().getSystemIcon(fileToDisplay);
            }

            iconLabel.setIcon(fitIconInsideSquare(sys, boxSize));
        }
        if (!hasTypeOvl && !isShortcut) return iconLabel;


        // ── Monta JLayeredPane ────────────────────────────────────────
        JLayeredPane layered = new JLayeredPane();
        layered.setPreferredSize(new Dimension(boxSize, boxSize));
        layered.setMaximumSize(new Dimension(boxSize, boxSize));   // impede que BoxLayout estique
        layered.setAlignmentX(Component.CENTER_ALIGNMENT);        // centraliza no BoxLayout
        layered.setOpaque(false);

        iconLabel.setBounds(0, 0, boxSize, boxSize);
        layered.add(iconLabel, JLayeredPane.DEFAULT_LAYER);

        ratingOverlay = new RatingOverlay(fileInfo.getRating()); // rating 0 = não desenha nada
        ratingOverlay.setBounds(0, 0, boxSize, boxSize);
        ratingOverlay.setVisible(showRatingOverlay && fileInfo.getRating() > 0);
        layered.add(ratingOverlay, JLayeredPane.PALETTE_LAYER);

        // Em createIconLabel() — remova o if interno de showExtensionFileOverlay:
        if (hasTypeOvl) {
            typeOverlay = new TypeOverlay(ext, fileType);
            typeOverlay.setBounds(0, 0, boxSize, boxSize);
            typeOverlay.setVisible(showExtensionFileOverlay); // ← visibilidade inicial
            layered.add(typeOverlay, JLayeredPane.PALETTE_LAYER);
        }

        // Seta de atalho — canto inferior esquerdo, sempre acima dos demais
        if (isShortcut) {
            ShortcutOverlay shortcutOverlay = new ShortcutOverlay();
            shortcutOverlay.setBounds(0, 0, boxSize, boxSize);
            layered.add(shortcutOverlay, JLayeredPane.MODAL_LAYER);
        }

        return layered;
    }


    private void loadCustomIcon(String extension, FileType fileType,
                                int boxSize, JLabel target) {
        // Chave de cache inclui extensão para diferenciar doc de docx
        String cacheKey = "custom_"
                + (extension != null ? extension.toLowerCase() : "")
                + "_" + (fileType != null ? fileType.name() : "")
                + "_" + boxSize;

        ImageIcon cached = ICON_CACHE.get(cacheKey);
        if (cached != null) {
            target.setIcon(cached);
            return;
        }

        new SwingWorker<ImageIcon, Void>() {
            @Override
            protected ImageIcon doInBackground() {
                // MODIFICADO: resolve passando extensão + tipo
                BufferedImage src = IconService.resolve(extension, fileType);
                if (src == null) return null;

                BufferedImage fitted = fitInsideSquare(src, boxSize);
                ImageIcon icon = new ImageIcon(fitted);
                ICON_CACHE.put(cacheKey, icon);
                return icon;
            }

            @Override
            protected void done() {
                try {
                    ImageIcon icon = get();
                    if (icon != null) {
                        SwingUtilities.invokeLater(() -> target.setIcon(icon));
                    } else {
                        Icon sys = FileSystemView.getFileSystemView()
                                .getSystemIcon(new File(fileInfo.getPath()));
                        SwingUtilities.invokeLater(() ->
                                target.setIcon(fitIconInsideSquare(sys, boxSize)));
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }.execute();
    }

    /**
     * Carrega imagem e aplica fitInsideSquare em vez de scaleWithPreset.
     */
    void loadThumbnailFit(File file, int boxSize, JLabel target) {
        String key = "fit_" + file.getAbsolutePath() + "_" + boxSize;
        ImageIcon cached = ICON_CACHE.get(key);
        if (cached != null) {
            target.setIcon(cached);
            return;
        }

        new SwingWorker<ImageIcon, Void>() {
            @Override
            protected ImageIcon doInBackground() throws Exception {
                BufferedImage raw = loadThumbnail(file, boxSize, Preset.MEDIO);
                if (raw == null) return null;
                BufferedImage fitted = fitInsideSquare(raw, boxSize);
                ImageIcon icon = new ImageIcon(fitted);
                ICON_CACHE.put(key, icon);
                return icon;
            }

            @Override
            protected void done() {
                try {
                    ImageIcon ic = get();
                    SwingUtilities.invokeLater(() ->
                            target.setIcon(ic != null ? ic
                                    : fitIconInsideSquare(
                                    FileSystemView.getFileSystemView().getSystemIcon(file), boxSize)));
                } catch (Exception e) {
                    SwingUtilities.invokeLater(() ->
                            target.setIcon(fitIconInsideSquare(
                                    FileSystemView.getFileSystemView().getSystemIcon(file), boxSize)));
                }
            }
        }.execute();
    }

    private void loadVideoThumbnailFit(File file, int boxSize, JLabel target) {
        String key = "vidfit_" + file.getAbsolutePath() + "_" + boxSize;

        // 1. Cache em memória — retorno imediato
        ImageIcon cached = ICON_CACHE.get(key);
        if (cached != null) {
            target.setIcon(cached);
            return;
        }

        // 2. Cache em disco
        BufferedImage disk = THUMBNAIL_CACHE.loadCachedThumbnail(file, boxSize);
        if (disk != null) {
            ImageIcon ic = new ImageIcon(fitInsideSquare(disk, boxSize));
            ICON_CACHE.put(key, ic);
            target.setIcon(ic);
            return;
        }

        // 3. Já está sendo processado — registra o target para
        //    receber o ícone quando o worker terminar
        if (THUMBNAIL_CACHE.isProcessing(file, boxSize)) {
            registerPendingTarget(key, target);
            return;
        }

        // 4. Processa em background
        THUMBNAIL_CACHE.markAsProcessing(file, boxSize);
        registerPendingTarget(key, target);

        THUMBNAIL_EXECUTOR.submit(() -> {
            try {

                BufferedImage raw = extractVideoThumbnail(file, boxSize);
                ImageIcon ic;

                if (raw != null) {
                    BufferedImage fitted = fitInsideSquare(raw, boxSize);
                    THUMBNAIL_CACHE.saveThumbnailToCache(file, boxSize, ThumbnailCacheManager.toRGB(fitted));
                    ic = new ImageIcon(fitted);
                } else {
                    // Fallback: ícone do sistema centralizado
                    Icon sys = FileSystemView.getFileSystemView().getSystemIcon(file);
                    ic = fitIconInsideSquare(sys, boxSize);
                }

                // Salva no cache em memória
                ICON_CACHE.put(key, ic);

                // Notifica TODOS os targets pendentes para esta key
                // (podem existir múltiplos cards do mesmo vídeo na tela)
                final ImageIcon finalIc = ic;
                SwingUtilities.invokeLater(() -> flushPendingTargets(key, finalIc));

            } catch (Exception e) {
                System.err.println("Erro ao processar thumbnail: " + file.getName());
                Icon sys = FileSystemView.getFileSystemView().getSystemIcon(file);
                ImageIcon fallback = fitIconInsideSquare(sys, boxSize);
                ICON_CACHE.put(key, fallback);
                SwingUtilities.invokeLater(() -> flushPendingTargets(key, fallback));
            } finally {
                THUMBNAIL_CACHE.unmarkAsProcessing(file, boxSize);
            }
        });
    }

    /**
     * PDF: aplica fitInsideSquare após renderizar a página.
     */
    private void loadPdfThumbnailFit(File file, int boxSize, JLabel target) {
        String key = "pdffit_" + file.getAbsolutePath() + "_" + boxSize;
        ImageIcon cached = ICON_CACHE.get(key);
        if (cached != null) {
            target.setIcon(cached);
            return;
        }

        new SwingWorker<ImageIcon, Void>() {
            @Override
            protected ImageIcon doInBackground() throws IOException {
                BufferedImage raw = extractPdfThumbnail(file, boxSize);
                if (raw == null) return null;
                BufferedImage fitted = fitInsideSquare(raw, boxSize);
                ImageIcon ic = new ImageIcon(fitted);
                ICON_CACHE.put(key, ic);
                return ic;
            }

            @Override
            protected void done() {
                try {
                    ImageIcon ic = get();
                    SwingUtilities.invokeLater(() ->
                            target.setIcon(ic != null ? ic
                                    : fitIconInsideSquare(
                                    FileSystemView.getFileSystemView().getSystemIcon(file), boxSize)));
                } catch (Exception e) {
                    SwingUtilities.invokeLater(() ->
                            target.setIcon(fitIconInsideSquare(
                                    FileSystemView.getFileSystemView().getSystemIcon(file), boxSize)));
                }
            }
        }.execute();
    }

    /**
     * Atualiza o overlay de estrelas sem recriar o painel inteiro.
     */
    public void updateRatingOverlay(int newRating) {
        fileInfo.setRating(newRating);
        if (ratingOverlay != null) {
            ratingOverlay.setRating(newRating);
            ratingOverlay.setVisible(showRatingOverlay && newRating > 0);
            ratingOverlay.repaint(); // ← garante repaint do overlay

            // Força o pai (JLayeredPane) a se repintar também
            Container parent = ratingOverlay.getParent();
            if (parent != null) parent.repaint();
        }
    }

    /**
     * Aplica a visibilidade global a este painel.
     * Chamado quando o usuário liga/desliga pelo menu de contexto.
     */
    public void applyOverlayVisibility() {
        if (ratingOverlay != null) {
            ratingOverlay.setVisible(showRatingOverlay && fileInfo.getRating() > 0);
        }
    }

    public void applyExtensionTypeVisibility() {
        if (typeOverlay != null) {
            typeOverlay.setVisible(showExtensionFileOverlay);
        }
    }


    public void applyAnimatedGifVisibility() {
        // Só precisa recriar se o arquivo for GIF animado
        String ext = fileInfo.getExtension();
        if (!ext.equalsIgnoreCase("gif")) return;
        if (!AnimatedGifThumb.isAnimatedGif(displayFile)) return;

        // Invalida cache para forçar recriação pelo caminho correto
        String cacheKey = "gif_" + displayFile.getAbsolutePath() + "_" + thumbSize;
        ICON_CACHE.remove(cacheKey);

        SwingUtilities.invokeLater(() -> {
            JComponent newIcon = createIconLabel(); // lerá AnimatedGifThumb.isShowAnimatedGif()

            int idx = -1;
            for (int i = 0; i < getComponentCount(); i++) {
                if (getComponent(i) == iconSlot) {
                    idx = i;
                    break;
                }
            }
            if (idx < 0) return;

            remove(iconSlot);
            add(newIcon, idx);
            newIcon.setAlignmentX(Component.CENTER_ALIGNMENT);
            iconSlot = newIcon;

            revalidate();
            repaint();
        });
    }

    /**
     * Carrega a imagem em baixa resolução e retorna com proporção original.
     * NÃO força quadrado — deixa fitInsideSquare() fazer o encaixe.
     * Substitui o loadThumbnail() anterior.
     */
    private BufferedImage loadThumbnail(File file, int targetSize, Preset preset)
            throws IOException {

        try (ImageInputStream in = ImageIO.createImageInputStream(file)) {
            if (in == null) return null;

            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) return null;

            ImageReader reader = readers.next();
            reader.setInput(in);

            int origW = reader.getWidth(0);
            int origH = reader.getHeight(0);

            // Subsampling proporcional ao preset (igual ao original)
            int subsample = switch (preset) {
                case RAPIDO -> Math.max(2, Math.min(origW, origH) / (targetSize * 2));
                case MEDIO -> Math.max(1, Math.min(origW, origH) / targetSize);
                case ALTA_QUALIDADE -> 1;
            };

            ImageReadParam param = reader.getDefaultReadParam();
            param.setSourceSubsampling(subsample, subsample, 0, 0);

            BufferedImage lowRes = reader.read(0, param);
            reader.dispose();

            // MODIFICADO: escala mantendo proporção em vez de forçar quadrado
            return scaleProportional(lowRes, targetSize);
        }
    }

    /**
     * Escala a imagem para que o lado maior caiba em maxSize,
     * mantendo a proporção original. Substitui scaleWithPreset().
     */
    private BufferedImage scaleProportional(BufferedImage src, int maxSize) {
        if (src == null) return null;

        int srcW = src.getWidth();
        int srcH = src.getHeight();

        // Escala pelo lado maior
        double scale = (double) maxSize / Math.max(srcW, srcH);
        int dstW = Math.max(1, (int) (srcW * scale));
        int dstH = Math.max(1, (int) (srcH * scale));

        BufferedImage dst = new BufferedImage(dstW, dstH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = dst.createGraphics();
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g2.setRenderingHint(RenderingHints.KEY_RENDERING,
                RenderingHints.VALUE_RENDER_QUALITY);
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                RenderingHints.VALUE_ANTIALIAS_ON);
        g2.drawImage(src, 0, 0, dstW, dstH, null);
        g2.dispose();
        return dst;
    }

    private BufferedImage scaleWithPreset(BufferedImage src, int size, Preset preset) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = img.createGraphics();

        switch (preset) {

            case RAPIDO:
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                        RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                g2.setRenderingHint(RenderingHints.KEY_RENDERING,
                        RenderingHints.VALUE_RENDER_SPEED);
                break;

            case MEDIO:
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                        RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g2.setRenderingHint(RenderingHints.KEY_RENDERING,
                        RenderingHints.VALUE_RENDER_QUALITY);
                break;

            case ALTA_QUALIDADE:
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                        RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g2.setRenderingHint(RenderingHints.KEY_RENDERING,
                        RenderingHints.VALUE_RENDER_QUALITY);
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                        RenderingHints.VALUE_ANTIALIAS_ON);
                break;
        }

        g2.drawImage(src, 0, 0, size, size, null);
        g2.dispose();

        return img;
    }

    public Icon resizeIcon(Icon icon, int size) {
        if (icon == null) return null;

        BufferedImage img = new BufferedImage(
                icon.getIconWidth(),
                icon.getIconHeight(),
                BufferedImage.TYPE_INT_ARGB
        );

        Graphics2D g2 = img.createGraphics();
        icon.paintIcon(null, g2, 0, 0);
        g2.dispose();

        // Agora redimensiona a imagem
        Image scaled = img.getScaledInstance(size, size, Image.SCALE_SMOOTH);
        return new ImageIcon(scaled);
    }

    private ImageIcon getOrCache(String key, Supplier<ImageIcon> generator) {
        return ICON_CACHE.computeIfAbsent(key, k -> generator.get());
    }

    private BufferedImage extractVideoThumbnail(File file, int size) {
        try {
            VideoThumbnail.Result result = VideoThumbnail.builder(file.getAbsolutePath())
                    .position(0.33)
                   .size(size, size)   // ← redimensiona já no C, evita alocar imagem grande
                    .capture();

            if (result == null) {
                System.err.println("VideoThumbnail retornou null: " + file.getName());
                return null;
            }

            return scaleWithPreset(result.image(), size, Preset.MEDIO);

        } catch (Exception e) {
            System.err.println("Erro ao extrair thumbnail: " + file.getName());
            e.printStackTrace();
            return null;
        }
    }

    private void loadPdfThumbnailAsync(File file, int size, JLabel target) {
        String key = "pdf_" + file.getAbsolutePath() + "_" + size;

        ImageIcon cached = ICON_CACHE.get(key);
        if (cached != null) {
            target.setIcon(cached);
            return;
        }

        new SwingWorker<ImageIcon, Void>() {
            @Override
            protected ImageIcon doInBackground() throws Exception {
                BufferedImage img = extractPdfThumbnail(file, size);
                if (img == null) return null;

                ImageIcon ic = new ImageIcon(img);
                ICON_CACHE.put(key, ic);
                return ic;
            }

            @Override
            protected void done() {
                try {
                    ImageIcon ic = get();
                    if (ic != null) target.setIcon(ic);
                    else target.setIcon(getSystemIconCached(file, size));
                } catch (Exception e) {
                    target.setIcon(getSystemIconCached(file, size));
                }
            }
        }.execute();
    }

    private BufferedImage extractPdfThumbnail(File file, int size) throws IOException {
        PDDocument document;
        try {
            document = Loader.loadPDF(file);
            PDFRenderer renderer = new PDFRenderer(document);

            // renderiza página 0
            BufferedImage page = renderer.renderImageWithDPI(0, 64); // bem rápido
            return scaleWithPreset(page, size, Preset.MEDIO);

        } catch (InvalidPasswordException e) {
            InputStream inputStream = getClass().getResourceAsStream("/icons/types/document.png");
            assert inputStream != null;
            BufferedImage page = ImageIO.read(inputStream);
            return scaleWithPreset(page, size, Preset.MEDIO);

        } catch (Exception e) {
            e.printStackTrace();
            return null;
        }

    }

    private String createTooltip() {
        return String.format(
                "<html><b>%s</b><br>Tamanho: %.2f MB<br>Tipo: %s<br>Caminho: %s</html>",
                displayFile.getName(),
                fileInfo.getSize() / (1024.0 * 1024.0),
                fileInfo.getFileType(),
                displayFile.getParent()
        );
    }

    private Icon getSystemIconCached(File file, int size) {
        String key = "sys_" + file.getAbsolutePath() + "_" + size;

        return getOrCache(key, () -> {
            Icon sysIcon = FileSystemView.getFileSystemView().getSystemIcon(file);
            return (ImageIcon) resizeIcon(sysIcon, size);
        });

    }

    /**
     * Carrega thumbnail de IMAGEM de forma assíncrona
     * USA APENAS CACHE EM MEMÓRIA (não salva em disco)
     */
    private void loadThumbnailAsyncCached(File file, int size, Preset preset, JLabel target) {
        String key = "thumb_" + file.getAbsolutePath() + "_" + size + "_" + preset;

        // Verifica APENAS cache em memória
        ImageIcon cached = ICON_CACHE.get(key);
        if (cached != null) {
            target.setIcon(cached);
            return;
        }

        // Gera thumbnail em background (SEM salvar em disco)
        new SwingWorker<ImageIcon, Void>() {
            @Override
            protected ImageIcon doInBackground() throws Exception {
                BufferedImage img = loadThumbnail(file, size, preset);
                if (img == null) return null;

                // Salva APENAS no cache em memória
                ImageIcon icon = new ImageIcon(img);
                ICON_CACHE.put(key, icon);
                return icon;
            }

            @Override
            protected void done() {
                try {
                    ImageIcon icon = get();
                    if (icon != null) {
                        SwingUtilities.invokeLater(() -> target.setIcon(icon));
                    } else {
                        SwingUtilities.invokeLater(() ->
                                target.setIcon(getSystemIconCached(file, size)));
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                    SwingUtilities.invokeLater(() ->
                            target.setIcon(getSystemIconCached(file, size)));
                }
            }
        }.execute();
    }

    private String shortName(String name, int maxLen) {
        if (name.length() <= maxLen) return name;
        return name.substring(0, maxLen - 3) + "...";
    }

    public void setClickListener(ResultsPanel.FileItemClickListener listener) {
        this.clickListener = listener;
    }

    public File getFile() {
        return displayFile;
    }

    public FileInfo getFileInfo() {
        return fileInfo;
    }

    /**
     * Ativa o modo de transferência neste card:
     * exibe o checkbox de seleção e registra o clique no TransferService.
     */
    public void enableTransferMode(TransferService tm) {
        this.transferService = tm;

        // Recria DragAction com referência ao TransferService
        dragAction = new DragAction(() -> displayFile, this, tm);

        if (selectionCheckbox == null) {
            selectionCheckbox = new SelectionCheckbox();
            selectionCheckbox.setEnabled(false);
            selectionCheckbox.setBounds(4, 4, 22, 22);
            selectionCheckbox.setSelected(tm.isSelected(displayFile));

            selectionCheckbox.addActionListener(e -> {
                tm.toggleSelection(displayFile);      // ← adiciona
                updateModeBackground();
            });

            // Adiciona ao JLayeredPane se iconSlot for um, senão cria um wrapper
            if (iconSlot instanceof JLayeredPane lp) {
                lp.add(selectionCheckbox, JLayeredPane.DRAG_LAYER);
            } else {
                // Converte iconSlot em JLayeredPane
                int idx = -1;
                for (int i = 0; i < getComponentCount(); i++) {
                    if (getComponent(i) == iconSlot) {
                        idx = i;
                        break;
                    }
                }
                if (idx >= 0) {
                    int bs = this.thumbSize;
                    JLayeredPane lp = new JLayeredPane();
                    lp.setPreferredSize(new Dimension(bs, bs));
                    lp.setMaximumSize(new Dimension(bs, bs));
                    lp.setAlignmentX(Component.CENTER_ALIGNMENT);

                    iconSlot.setBounds(0, 0, bs, bs);
                    lp.add(iconSlot, JLayeredPane.DEFAULT_LAYER);
                    lp.add(selectionCheckbox, JLayeredPane.DRAG_LAYER);

                    remove(idx);
                    add(lp, idx);
                    iconSlot = lp;
                    revalidate();
                    repaint();
                }
            }
        }
    }

    /**
     * Abre o seletor de destino e executa COPY ou MOVE.
     */
    public void requestTransfer(TransferMode mode, Runnable onDone) {
        Window owner = SwingUtilities.getWindowAncestor(this);
        int n = transferService.getSelectedCount();
        if (n <= 0) return;

        new DestinationChooserDialog(owner, mode,
                transferService.getSelectedCount(),
                dest -> performTransfer(mode, dest, onDone))
                .setVisible(true);
    }

    private void performTransfer(TransferMode mode, File dest, Runnable onDone) {
        // Sinaliza que transferência está em andamento
        resultsPanel.getFileExplorerSwing()
                .getController()
                .setTransferInProgress(true);

        Window owner = SwingUtilities.getWindowAncestor(this);
        int total = transferService.getSelectedCount();
        TransferProgressDialog progress = new TransferProgressDialog(owner, mode, total);
        SwingUtilities.invokeLater(() -> progress.setVisible(true));

        transferService.execute(mode, dest, new TransferService.TransferListener() {
            @Override
            public void onProgress(int done, int t, String file) {
                progress.update(done, t, file);
            }
            @Override
            public void onCompleted(int success, int failed) {
                progress.dispose();
                String msg = String.format("✅ %d transferido(s)"
                        + (failed > 0 ? "\n⚠️ %d com erro" : ""), success, failed);
                JOptionPane.showMessageDialog(owner, msg);

                // Libera o flag de transferência antes do refresh
                resultsPanel.getFileExplorerSwing()
                        .getController()
                        .setTransferInProgress(false);

                // Força sync + refresh imediato
                resultsPanel.getFileExplorerSwing()
                        .getController()
                        .resumeAfterEdit();

                if (onDone != null) onDone.run();
            }

            @Override
            public void onError(String message) {
                progress.dispose();
                JOptionPane.showMessageDialog(owner, "Erro: " + message,
                        "Erro", JOptionPane.ERROR_MESSAGE);
            }
        });
    }

    /**
     * Apagar com confirmação.
     */
    public void requestDelete(Runnable onDone) {
        Window owner = SwingUtilities.getWindowAncestor(this);
        int n = transferService.getSelectedCount();
        if (n <= 0) return;

        int opt = JOptionPane.showConfirmDialog(owner,
                "Apagar " + n + " item(s) permanentemente?\nEsta ação não pode ser desfeita.",
                "Confirmar exclusão", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (opt != JOptionPane.YES_OPTION) return;

        TransferProgressDialog progress =
                new TransferProgressDialog(owner, TransferMode.DELETE, n);
        SwingUtilities.invokeLater(() -> progress.setVisible(true));

        transferService.executeDelete(new TransferService.TransferListener() {
            @Override
            public void onProgress(int done, int t, String file) {
                progress.update(done, t, file);
            }
            @Override
            public void onCompleted(int success, int failed) {
                progress.dispose();
                JOptionPane.showMessageDialog(owner, "✅ " + success + " apagado(s).");

                resultsPanel.getFileExplorerSwing()
                        .getController()
                        .setTransferInProgress(false);

                resultsPanel.getFileExplorerSwing()
                        .getController()
                        .resumeAfterEdit();

                if (onDone != null) onDone.run();
            }

            @Override
            public void onError(String m) {
                progress.dispose();
                JOptionPane.showMessageDialog(owner, "Erro: " + m,
                        "Erro", JOptionPane.ERROR_MESSAGE);
            }
        });
    }

    /**
     * Remove o checkbox e desativa listeners de transferência.
     */
    public void disableTransferMode() {
        this.transferService = null;
        if (selectionCheckbox != null) {
            if (selectionCheckbox.getParent() != null)
                selectionCheckbox.getParent().remove(selectionCheckbox);
            selectionCheckbox = null;
        } // ← restaura cor
        updateModeBackground();
        revalidate();
        repaint();

        // Restaura DragAction sem TransferService
        dragAction = new DragAction(() -> displayFile, this, null);
    }

    public void enableEditMode(EditModeManager em) {
        // Só mostra checkbox em arquivos aceitos pelo modo de edição
        if (!EditModeManager.isAccepted(displayFile)) return;

        this.editModeManager = em;  // use um campo separado, ex.: editManager

        if (editSelectionCheckbox == null) {
            editSelectionCheckbox = new SelectionCheckbox();
            editSelectionCheckbox.setEnabled(false);
            // Borda verde para diferenciar do modo de transferência (azul)
            editSelectionCheckbox.setBounds(4, 4, 22, 22);
            editSelectionCheckbox.setSelected(em.isSelected(displayFile));
            editSelectionCheckbox.addActionListener(e -> {
                em.toggleSelection(displayFile);    // ← adiciona
                updateModeBackground();
            });

            if (iconSlot instanceof JLayeredPane lp) {
                lp.add(editSelectionCheckbox, JLayeredPane.DRAG_LAYER);
            } else {
                int idx = -1;
                for (int i = 0; i < getComponentCount(); i++) {
                    if (getComponent(i) == iconSlot) {
                        idx = i;
                        break;
                    }
                }
                if (idx >= 0) {
                    int bs = this.thumbSize;
                    JLayeredPane lp = new JLayeredPane();
                    lp.setPreferredSize(new Dimension(bs, bs));
                    lp.setMaximumSize(new Dimension(bs, bs));
                    lp.setAlignmentX(Component.CENTER_ALIGNMENT);
                    iconSlot.setBounds(0, 0, bs, bs);
                    lp.add(iconSlot, JLayeredPane.DEFAULT_LAYER);
                    lp.add(editSelectionCheckbox, JLayeredPane.DRAG_LAYER);
                    remove(idx);
                    add(lp, idx);
                    iconSlot = lp;
                    revalidate();
                    repaint();
                }
            }
        }
    }

    public void disableEditMode() {
        if (editSelectionCheckbox != null) {
            if (editSelectionCheckbox.getParent() != null)
                editSelectionCheckbox.getParent().remove(editSelectionCheckbox);
            editSelectionCheckbox = null;
        }  // ← restaura cor
        updateModeBackground();
        revalidate();
        repaint();
    }

    public void enableRenameMode(RenameModeManager rm) {
        if (!rm.accepts(displayFile)) return;

        this.renameModeManager = rm;

        if (renameSelectionCheckbox == null) {
            renameSelectionCheckbox = new SelectionCheckbox();
            renameSelectionCheckbox.setEnabled(false);
            // Cor laranja para arquivos, amarelo-torrado para pastas
            Color bg = rm.getMode() == RenameMode.FILES
                    ? new Color(60, 120, 30, 70)
                    : new Color(140, 80, 10, 70);
            renameSelectionCheckbox.setBackground(bg);
            renameSelectionCheckbox.setBounds(4, 4, 20, 20);
            renameSelectionCheckbox.setSelected(rm.isSelected(displayFile));
            renameSelectionCheckbox.addActionListener(e -> {
                rm.toggleSelection(displayFile);  // ← adiciona
                updateModeBackground();
            });

            if (iconSlot instanceof JLayeredPane lp) {
                lp.add(renameSelectionCheckbox, JLayeredPane.DRAG_LAYER);
            } else {
                int idx = -1;
                for (int i = 0; i < getComponentCount(); i++) {
                    if (getComponent(i) == iconSlot) {
                        idx = i;
                        break;
                    }
                }
                if (idx >= 0) {
                    int bs = this.thumbSize;
                    JLayeredPane lp = new JLayeredPane();
                    lp.setPreferredSize(new Dimension(bs, bs));
                    lp.setMaximumSize(new Dimension(bs, bs));
                    lp.setAlignmentX(Component.CENTER_ALIGNMENT);
                    iconSlot.setBounds(0, 0, bs, bs);
                    lp.add(iconSlot, JLayeredPane.DEFAULT_LAYER);
                    lp.add(renameSelectionCheckbox, JLayeredPane.DRAG_LAYER);
                    remove(idx);
                    add(lp, idx);
                    iconSlot = lp;
                    revalidate();
                    repaint();
                }
            }
        }
    }

    public void disableRenameMode() {
        if (renameSelectionCheckbox != null) {
            if (renameSelectionCheckbox.getParent() != null)
                renameSelectionCheckbox.getParent().remove(renameSelectionCheckbox);
            renameSelectionCheckbox = null;
        }
        renameModeManager = null;
        updateModeBackground();
        revalidate();
        repaint();
    }

    public void updateModeBackground() {
        boolean transferChecked = selectionCheckbox != null && selectionCheckbox.isSelected();
        boolean editChecked = editSelectionCheckbox != null && editSelectionCheckbox.isSelected();
        boolean renameChecked = renameSelectionCheckbox != null && renameSelectionCheckbox.isSelected();
        boolean compressChecked = compressSelectionCheckbox != null && compressSelectionCheckbox.isSelected();
        boolean videoConverterChecked = videoConverterSelectionCheckbox != null && videoConverterSelectionCheckbox.isSelected();


        if (transferChecked) {
            setBackground(UIConfig.accent());
        } else if (editChecked) {
            setBackground(UIConfig.accent());
        } else if (renameChecked) {
            setBackground(UIConfig.accent());
        } else if (compressChecked) {
            setBackground(UIConfig.accent());
        } else if (videoConverterChecked) {
            setBackground(UIConfig.accent());


        } else {
            setBackground(selected ? UIConfig.SELECTED_COLOR : normalColor);
        }
        repaint();
        //  NOVO: repinta área do pai para limpar borda anterior

        Container parent = getParent();
        if (parent != null) {
            // Invalida a região do pai que cobre este componente
            // incluindo 2px extras para cobrir a borda anterior
            parent.repaint(
                    getX() - 2,
                    getY() - 2,
                    getWidth() + 4,
                    getHeight() + 4
            );
        }
    }

    public enum Preset {
        RAPIDO,
        MEDIO,
        ALTA_QUALIDADE
    }


    //Compress Mode
    public void enableCompressMode(CompressModeManager em) {

        this.compressModeManager = em;  // use um campo separado, ex.: editManager

        if (compressSelectionCheckbox == null) {
            compressSelectionCheckbox = new SelectionCheckbox();
            compressSelectionCheckbox.setEnabled(false);
            // Borda verde para diferenciar do modo de transferência (azul)
            compressSelectionCheckbox.setBounds(4, 4, 22, 22);
            compressSelectionCheckbox.setSelected(em.isSelected(displayFile));
            compressSelectionCheckbox.addActionListener(e -> {
                em.toggleSelection(displayFile);    // ← adiciona
                updateModeBackground();
            });

            if (iconSlot instanceof JLayeredPane lp) {
                lp.add(compressSelectionCheckbox, JLayeredPane.DRAG_LAYER);
            } else {
                int idx = -1;
                for (int i = 0; i < getComponentCount(); i++) {
                    if (getComponent(i) == iconSlot) {
                        idx = i;
                        break;
                    }
                }
                if (idx >= 0) {
                    int bs = this.thumbSize;
                    JLayeredPane lp = new JLayeredPane();
                    lp.setPreferredSize(new Dimension(bs, bs));
                    lp.setMaximumSize(new Dimension(bs, bs));
                    lp.setAlignmentX(Component.CENTER_ALIGNMENT);
                    iconSlot.setBounds(0, 0, bs, bs);
                    lp.add(iconSlot, JLayeredPane.DEFAULT_LAYER);
                    lp.add(compressSelectionCheckbox, JLayeredPane.DRAG_LAYER);
                    remove(idx);
                    add(lp, idx);
                    iconSlot = lp;
                    revalidate();
                    repaint();
                }
            }
        }
    }

    public void disableCompressMode() {
        if (compressSelectionCheckbox != null) {
            if (compressSelectionCheckbox.getParent() != null)
                compressSelectionCheckbox.getParent().remove(compressSelectionCheckbox);
            compressSelectionCheckbox = null;
        }  // ← restaura cor
        updateModeBackground();
        revalidate();
        repaint();
    }

    //video converter
    public void enableVideoConverterMode(VideoConverterModeManager em) {
        // Só mostra checkbox em arquivos aceitos pelo modo de edição
        if (!VideoConverterModeManager.isAccepted(displayFile)) return;

        this.videoConverterModeManager = em;  // use um campo separado, ex.: editManager

        if (videoConverterSelectionCheckbox == null) {
            videoConverterSelectionCheckbox = new SelectionCheckbox();
            videoConverterSelectionCheckbox.setEnabled(false);
            // Borda verde para diferenciar do modo de transferência (azul)
            videoConverterSelectionCheckbox.setBounds(4, 4, 22, 22);
            videoConverterSelectionCheckbox.setSelected(em.isSelected(displayFile));
            videoConverterSelectionCheckbox.addActionListener(e -> {
                em.toggleSelection(displayFile);    // ← adiciona
                updateModeBackground();
            });

            if (iconSlot instanceof JLayeredPane lp) {
                lp.add(videoConverterSelectionCheckbox, JLayeredPane.DRAG_LAYER);
            } else {
                int idx = -1;
                for (int i = 0; i < getComponentCount(); i++) {
                    if (getComponent(i) == iconSlot) {
                        idx = i;
                        break;
                    }
                }
                if (idx >= 0) {
                    int bs = this.thumbSize;
                    JLayeredPane lp = new JLayeredPane();
                    lp.setPreferredSize(new Dimension(bs, bs));
                    lp.setMaximumSize(new Dimension(bs, bs));
                    lp.setAlignmentX(Component.CENTER_ALIGNMENT);
                    iconSlot.setBounds(0, 0, bs, bs);
                    lp.add(iconSlot, JLayeredPane.DEFAULT_LAYER);
                    lp.add(videoConverterSelectionCheckbox, JLayeredPane.DRAG_LAYER);
                    remove(idx);
                    add(lp, idx);
                    iconSlot = lp;
                    revalidate();
                    repaint();
                }
            }
        }
    }
    public void disableVideoConverterMode() {
        if (videoConverterSelectionCheckbox != null) {
            if (videoConverterSelectionCheckbox.getParent() != null)
                videoConverterSelectionCheckbox.getParent().remove(videoConverterSelectionCheckbox);
            videoConverterSelectionCheckbox = null;
        }  // ← restaura cor
        updateModeBackground();
        revalidate();
        repaint();
    }
}