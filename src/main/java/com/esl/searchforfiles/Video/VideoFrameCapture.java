package com.esl.searchforfiles.Video;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.File;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.CompletableFuture;

/**
 * Gerencia a captura de frames do vídeo em reprodução.
 *
 * Uso:
 *   VideoFrameCapture capture = new VideoFrameCapture(bridge, nativeCtx);
 *
 *   // Captura do frame atual → salva automaticamente
 *   capture.captureAndSave(parentWindow, videoFilePath, currentFrameNumber);
 *
 *   // Captura silenciosa (sem diálogos)
 *   capture.captureSilent(outputDir, videoFilePath, currentFrameNumber);
 *
 *   // Captura para memória (para processar antes de salvar)
 *   BufferedImage img = capture.captureToImage();
 */
public class VideoFrameCapture {

    // ── Formato padrão para nomes de arquivo ──────────────────────
    private static final DateTimeFormatter TS_FMT =
            DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS");

    private static final String DEFAULT_FORMAT = "png";

    // ── Pasta padrão de saída ─────────────────────────────────────
    private File defaultOutputDir = new File(
            System.getProperty("user.home"), "Capturas");

    private final FFmpegBridge bridge;
    private final long  nativeCtx;

    // ── Configurações ─────────────────────────────────────────────
    private String  format         = DEFAULT_FORMAT; // "png" ou "jpg"
    private boolean silentCapture  = false;          // true = sem diálogos
    private boolean showPreview    = true;           // exibir preview após captura

    public VideoFrameCapture(FFmpegBridge bridge, long nativeCtx) {
        this.bridge     = bridge;
        this.nativeCtx  = nativeCtx;
    }

    // ── Configuração ──────────────────────────────────────────────
    public void setFormat(String fmt)          { this.format        = fmt; }
    public void setSilentCapture(boolean s)    { this.silentCapture = s;   }
    public void setShowPreview(boolean s)      { this.showPreview   = s;   }
    public void setDefaultOutputDir(File dir)  { this.defaultOutputDir = dir; }
    public File getDefaultOutputDir()          { return defaultOutputDir; }

    // ══════════════════════════════════════════════════════════════
    //  1. Captura rápida — salva automaticamente na pasta padrão
    // ══════════════════════════════════════════════════════════════

    /**
     * Captura o frame atual e salva na pasta padrão.
     * Exibe notificação após salvar (a menos que silentCapture = true).
     *
     * @param parent        Janela pai (para diálogos)
     * @param videoFilePath Caminho do vídeo (usado para nomear o arquivo)
     * @param currentFrame  Número do frame atual (usado no nome do arquivo)
     */
    public void captureAndSave(Component parent,
                               String videoFilePath,
                               long   currentFrame) {
        CompletableFuture.runAsync(() -> {
            try {
                File outFile = buildOutputFile(videoFilePath, currentFrame);
                ensureDir(outFile.getParentFile());

                // Salvar via JNI (mais rápido, direto do buffer nativo)
                int ret = bridge.saveFrameToFile(nativeCtx,
                        outFile.getAbsolutePath());

                if (ret == 0) {
                    onSaveSuccess(parent, outFile);
                } else {
                    // Fallback: salvar via Java
                    BufferedImage img = captureToImage();
                    if (img != null) {
                        saveImage(img, outFile);
                        onSaveSuccess(parent, outFile);
                    } else {
                        onSaveError(parent, "Não foi possível capturar o frame.");
                    }
                }
            } catch (Exception e) {
                onSaveError(parent, e.getMessage());
            }
        });
    }

    // ══════════════════════════════════════════════════════════════
    //  2. Captura com "Salvar como" (usuário escolhe pasta e nome)
    // ══════════════════════════════════════════════════════════════

    /**
     * Abre um JFileChooser para o usuário escolher onde salvar.
     */
    public void captureAndSaveAs(Component parent,
                                 String videoFilePath,
                                 long   currentFrame) {
        BufferedImage img = captureToImage();
        if (img == null) {
            onSaveError(parent, "Não foi possível capturar o frame.");
            return;
        }

        JFileChooser fc = new JFileChooser(defaultOutputDir);
        fc.setDialogTitle("Salvar captura de tela");
        fc.setSelectedFile(new File(defaultOutputDir,
                buildFileName(videoFilePath, currentFrame)));
        fc.addChoosableFileFilter(
                new FileNameExtensionFilter("PNG (*.png)", "png"));
        fc.addChoosableFileFilter(
                new FileNameExtensionFilter("JPEG (*.jpg)", "jpg"));
        fc.setFileFilter(fc.getChoosableFileFilters()[1]); // PNG default
        fc.setAcceptAllFileFilterUsed(false);

        if (fc.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) return;

        File selected = fc.getSelectedFile();

        // Garantir extensão correta
        String chosenExt = ((FileNameExtensionFilter) fc.getFileFilter())
                .getExtensions()[0];
        if (!selected.getName().toLowerCase().endsWith("." + chosenExt))
            selected = new File(selected.getAbsolutePath() + "." + chosenExt);

        try {
            ensureDir(selected.getParentFile());
            saveImage(img, selected);
            onSaveSuccess(parent, selected);
        } catch (Exception e) {
            onSaveError(parent, e.getMessage());
        }
    }

    // ══════════════════════════════════════════════════════════════
    //  3. Captura para memória (BufferedImage)
    // ══════════════════════════════════════════════════════════════

    /**
     * Captura o frame atual e retorna como BufferedImage.
     * Retorna null em caso de falha.
     */
    public BufferedImage captureToImage() {
        byte[] raw = bridge.captureCurrentFrame(nativeCtx);
        return raw != null ? unpackRGB(raw) : null;
    }

    /**
     * Captura o frame no timestamp indicado (em segundos).
     * Não altera a posição atual da reprodução de forma permanente
     * — o player deve ser resyncronizado após chamar este método.
     */
    public BufferedImage captureAtSeconds(double seconds) {
        byte[] raw = bridge.captureFrameAtSeconds(nativeCtx, seconds);
        return raw != null ? unpackRGB(raw) : null;
    }

    // ══════════════════════════════════════════════════════════════
    //  4. Captura silenciosa (batch / automática)
    // ══════════════════════════════════════════════════════════════

    /**
     * Captura sem nenhum diálogo ou notificação.
     * Ideal para uso em batch ou automações.
     *
     * @return O arquivo salvo, ou null em caso de falha.
     */
    public File captureSilent(File outputDir,
                              String videoFilePath,
                              long   currentFrame) {
        try {
            File out = new File(outputDir,
                    buildFileName(videoFilePath, currentFrame));
            ensureDir(outputDir);

            int ret = bridge.saveFrameToFile(nativeCtx, out.getAbsolutePath());
            if (ret == 0) return out;

            // Fallback Java
            BufferedImage img = captureToImage();
            if (img != null) { saveImage(img, out); return out; }

        } catch (Exception e) {
            System.err.println("[Capture] Erro: " + e.getMessage());
        }
        return null;
    }

    // ══════════════════════════════════════════════════════════════
    //  Internos
    // ══════════════════════════════════════════════════════════════

    /**
     * Desempacota o array [width(4)|height(4)|RGB24...] retornado pelo JNI
     * e constrói um BufferedImage TYPE_3BYTE_BGR.
     */
    private static BufferedImage unpackRGB(byte[] raw) {
        if (raw == null || raw.length < 8) return null;

        int w = readInt(raw, 0);
        int h = readInt(raw, 4);
        if (w <= 0 || h <= 0 || raw.length < 8 + w * h * 3) return null;

        BufferedImage img = new BufferedImage(
                w, h, BufferedImage.TYPE_3BYTE_BGR);
        byte[] dst = ((DataBufferByte) img.getRaster()
                .getDataBuffer()).getData();

        // RGB → BGR (Java usa BGR internamente)
        for (int i = 0, n = w * h; i < n; i++) {
            int src = 8 + i * 3;
            dst[i * 3]     = raw[src + 2]; // B
            dst[i * 3 + 1] = raw[src + 1]; // G
            dst[i * 3 + 2] = raw[src];     // R
        }
        return img;
    }

    private static int readInt(byte[] b, int off) {
        return ((b[off] & 0xFF) << 24) | ((b[off+1] & 0xFF) << 16)
                | ((b[off+2] & 0xFF) << 8) | (b[off+3] & 0xFF);
    }

    private void saveImage(BufferedImage img, File out) throws IOException {
        String ext = extension(out.getName());
        String fmt = ext.equals("jpg") || ext.equals("jpeg") ? "jpeg" : "png";
        if (!ImageIO.write(img, fmt, out))
            throw new IOException("ImageIO não suporta o formato: " + fmt);
    }

    private File buildOutputFile(String videoPath, long frame) {
        return new File(defaultOutputDir, buildFileName(videoPath, frame));
    }

    private String buildFileName(String videoPath, long frame) {
        String videoName = videoPath != null
                ? new File(videoPath).getName().replaceAll("\\.[^.]+$", "")
                : "video";
        String ts = LocalDateTime.now().format(TS_FMT);
        return videoName + "_frame" + frame + "_" + ts + "." + format;
    }

    private static String extension(String name) {
        int i = name.lastIndexOf('.');
        return i >= 0 ? name.substring(i + 1).toLowerCase() : "png";
    }

    private static void ensureDir(File dir) {
        if (dir != null && !dir.exists()) dir.mkdirs();
    }

    // ── Callbacks de UI ───────────────────────────────────────────

    private void onSaveSuccess(Component parent, File file) {
        if (silentCapture) {
            System.out.println("[Capture] Salvo: " + file.getAbsolutePath());
            return;
        }

        String msg = "Captura salva em:\n" + file.getAbsolutePath();

        if (showPreview) {
            // Exibir preview em miniatura junto com a notificação
            try {
                BufferedImage thumb = ImageIO.read(file);
                if (thumb != null) {
                    // Reduzir para 320px no lado maior para o preview
                    int maxPx  = 320;
                    int longest = Math.max(thumb.getWidth(), thumb.getHeight());
                    if (longest > maxPx) {
                        double s = (double) maxPx / longest;
                        int tw = (int)(thumb.getWidth()  * s);
                        int th = (int)(thumb.getHeight() * s);
                        BufferedImage scaled = new BufferedImage(
                                tw, th, BufferedImage.TYPE_INT_RGB);
                        scaled.getGraphics().drawImage(thumb, 0, 0, tw, th, null);
                        thumb = scaled;
                    }
                    ImageIcon icon = new ImageIcon(thumb);
                    SwingUtilities.invokeLater(() ->
                            JOptionPane.showMessageDialog(parent, msg,
                                    "Captura salva", JOptionPane.INFORMATION_MESSAGE,
                                    icon));
                    return;
                }
            } catch (Exception ignored) {}
        }

        SwingUtilities.invokeLater(() ->
                JOptionPane.showMessageDialog(parent, msg,
                        "Captura salva", JOptionPane.INFORMATION_MESSAGE));
    }

    private void onSaveError(Component parent, String reason) {
        System.err.println("[Capture] Erro: " + reason);
        if (!silentCapture) {
            SwingUtilities.invokeLater(() ->
                    JOptionPane.showMessageDialog(parent,
                            "Erro ao salvar captura:\n" + reason,
                            "Erro", JOptionPane.ERROR_MESSAGE));
        }
    }
}