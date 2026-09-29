package com.esl.searchforfiles.actions.imageEditor;

import com.esl.searchforfiles.actions.imageEditor.actions.ImageQuality.ImageQualityAction;
import com.esl.searchforfiles.localization.I18N;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

public class ImageSaveManager implements I18N.LanguageChangeListener {

    private final Component parent;
    private File lastDirectory = null;
    private java.util.function.Supplier<List<ActionCardPanel>> actionCardsSupplier;



    public ImageSaveManager(Component parent,
                            java.util.function.Supplier<List<ActionCardPanel>> actionCardsSupplier) {
        this.parent               = parent;
        this.actionCardsSupplier  = actionCardsSupplier;
        I18N.addLanguageChangeListener(this);
    }
    // ── API pública ────────────────────────────────────────────────

    /**
     * "Salvar": sobrescreve cada arquivo original com as ações aplicadas.
     * Pula arquivos com formato não suportado e informa ao final.
     *
     * @param images   imagens originais (mesma ordem de imageFiles)
     * @param files    arquivos originais de destino
     * @param actions  função que aplica as ações sobre cada imagem
     * @param onDone   callback chamado na EDT ao término (sucesso ou não)
     */
    public void saveAll(List<BufferedImage> images,
                        List<File> files,
                        UnaryOperator<BufferedImage> actions,
                        Consumer<List<File>> onDone) {
        int confirm = JOptionPane.showConfirmDialog(parent,
                I18N.get("imageSaveManager.saveAll.showConfirmDialog.text1") + files.size() + I18N.get("imageSaveManager.saveAll.showConfirmDialog.text2"),
                I18N.get("imageSaveManager.saveAll.showConfirmDialog.title"), JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE);
        if (confirm != JOptionPane.YES_OPTION) return;

        // Monta lista de targets: índice → (file, format)
        List<SaveTarget> targets = new ArrayList<>();
        for (int i = 0; i < files.size(); i++) {
            File f   = files.get(i);
            String e = extensionOf(f.getName());
            targets.add(new SaveTarget(i, f, e.equals("png") ? "png" : "jpg"));
        }

        writeBatch(images, targets, actions, onDone);
    }


    /**
     * "Salvar como": usuário escolhe pasta e formato via JnaFileChooser,
     * depois salva todas as imagens lá.
     *
     * @param images       imagens originais
     * @param files        arquivos originais (usados para montar nomes de saída)
     * @param originalDir  pasta dos originais (para aviso especial de sobrescrita)
     * @param actions      função que aplica as ações sobre cada imagem
     * @param onDone       callback chamado na EDT ao término
     */
    /**
     * "Salvar como": usuário escolhe pasta e formato via JnaFileChooser,
     * depois salva todas as imagens lá.
     *
     * @param images       imagens originais
     * @param files        arquivos originais (usados para montar nomes de saída)
     * @param originalDir  pasta dos originais (para aviso especial de sobrescrita)
     * @param actions      função que aplica as ações sobre cada imagem
     * @param onDone       callback chamado na EDT ao término
     */
    public void saveAllAs(List<BufferedImage> images,
                          List<File> files,
                          File originalDir,
                          UnaryOperator<BufferedImage> actions,
                          Consumer<List<File>> onDone) {

        // ── Escolha de formato ─────────────────────────────────────
        String[] fmtOptions = {"JPEG", "PNG", "GIF", "BMP", "WEBP", "TIFF", "PSD"};
        int fmtChoice = JOptionPane.showOptionDialog(parent,
                I18N.get("imageSaveManager.saveAllAs.showConfirmDialog.text"),
                I18N.get("imageSaveManager.saveAllAs.showConfirmDialog.title"),
                JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE,
                null, fmtOptions, fmtOptions[0]);
        if (fmtChoice < 0) return;
        String ext = "";
        switch(fmtChoice) {
            case 0 ->  ext = "jpg";
            case 1 ->  ext = "png";
            case 2 ->  ext = "gif";
            case 3 ->  ext = "bmp";
            case 4 ->  ext = "webp";
            case 5 ->  ext = "tiff";
            case 6 ->  ext = "psd";
        }
        // ── Escolha de pasta via JFileChooser (DIRECTORIES_ONLY) ──
        JFileChooser chooser = new JFileChooser(
                lastDirectory != null ? lastDirectory : originalDir);
        chooser.setDialogTitle(I18N.get("imageSaveManager.chooser.setDialogTitle"));
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setAcceptAllFileFilterUsed(false);

        if (chooser.showOpenDialog(parent) != JFileChooser.APPROVE_OPTION) return;

        File chosen = chooser.getSelectedFile();
        if (chosen == null) return;
        File destDir = chosen;   // chosen já É o diretório selecionado
        lastDirectory = destDir;

        // ── Monta destinos e detecta colisões ──────────────────────
        List<SaveTarget> targets = new ArrayList<>();
        List<String> willOverwrite = new ArrayList<>();

        for (int i = 0; i < files.size(); i++) {
            File dest = new File(destDir, baseName(files.get(i).getName()) + "." + ext);
            targets.add(new SaveTarget(i, dest, ext));
            if (dest.exists()) willOverwrite.add(dest.getName());
        }

        if (!willOverwrite.isEmpty()) {
            String hint = canonicalQuietly(destDir).equals(canonicalQuietly(originalDir))
                    ? I18N.get("imageSaveManager.willOverwrite.hint1")
                    : I18N.get("imageSaveManager.willOverwrite.hint2");
            int confirm = JOptionPane.showConfirmDialog(parent,
                    I18N.get("imageSaveManager.willOverwrite.showConfirmDialog.text1") + hint + I18N.get("imageSaveManager.willOverwrite.showConfirmDialog.text2")
                            + String.join(I18N.get("imageSaveManager.willOverwrite.showConfirmDialog.text3"), willOverwrite)
                            + I18N.get("imageSaveManager.willOverwrite.showConfirmDialog.text4"),
                    I18N.get("imageSaveManager.willOverwrite.showConfirmDialog.title"), JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE);
            if (confirm != JOptionPane.YES_OPTION) return;
        }

        writeBatch(images, targets, actions, onDone);
    }



    // ── Núcleo de escrita em lote ──────────────────────────────────

    private record SaveTarget(int imageIndex, File file, String format) {}

    private void writeBatch(List<BufferedImage> images,
                            List<SaveTarget> targets,
                            UnaryOperator<BufferedImage> actions,
                            Consumer<List<File>> onDone) {

        int total = targets.size();

        // Diálogo de progresso
        JDialog progress = new JDialog((Window) SwingUtilities.getWindowAncestor(parent),
                I18N.get("imageSaveManager.writeBatch.progress"), Dialog.ModalityType.MODELESS);
        progress.setSize(360, 110);
        progress.setLocationRelativeTo(parent);
        progress.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        progress.setResizable(false);

        JLabel statusLabel = new JLabel(I18N.get("imageSaveManager.writeBatch.statusLabel"), SwingConstants.CENTER);
        JProgressBar bar   = new JProgressBar(0, total);
        bar.setStringPainted(true);

        JPanel pp = new JPanel(new BorderLayout(8, 8));
        pp.setBorder(BorderFactory.createEmptyBorder(14, 16, 14, 16));
        pp.add(statusLabel, BorderLayout.NORTH);
        pp.add(bar,         BorderLayout.CENTER);
        progress.add(pp);
        progress.setVisible(true);

        new SwingWorker<List<String>, Integer>() {

            // Lista acumulada dos arquivos salvos com sucesso
            final List<File> savedFiles = new ArrayList<>();

            @Override
            protected List<String> doInBackground() {
                List<String> errors = new ArrayList<>();
                for (int i = 0; i < total; i++) {
                    SaveTarget t = targets.get(i);
                    try {
//                        BufferedImage result = actions.apply(images.get(t.imageIndex()));
//                        result = prepareForFormat(result, t.format());
//                        if (!ImageIO.write(result, t.format(), t.file()))
//                            throw new IOException(I18N.get("imageSaveManager.writeBatch.result.IOException") + t.format());
//                        savedFiles.add(t.file()); // ← registra somente os bem-sucedidos
                        BufferedImage result = actions.apply(images.get(t.imageIndex()));
                        // PNG com qualidade configurada: grava os bytes diretamente,
// ignorando o ImageIO que usaria nível zlib padrão (6) sem considerar
// a configuração do usuário.
                        if (t.format().equals("png") && hasPngQualityAction()) {
                            ImageQualityAction qa = getPngQualityAction();
                            if (!qa.writePngToFile(result, t.file()))
                                throw new IOException("Erro ao escrever PNG com compressão personalizada.");
                        } else {
                            result = prepareForFormat(result, t.format());
                            if (!ImageIO.write(result, t.format(), t.file()))
                                throw new IOException(I18N.get("imageSaveManager.writeBatch.result.IOException") + t.format());
                        }
                        savedFiles.add(t.file());

                    } catch (Exception ex) {
                        errors.add(t.file().getName() + ": " + ex.getMessage());
                    }
                    publish(i);
                }
                return errors;
            }

            @Override
            protected void process(List<Integer> chunks) {
                int last = chunks.get(chunks.size() - 1);
                bar.setValue(last + 1);
                statusLabel.setText(I18N.get("imageSaveManager.writeBatch.statusLabel2") + (last + 1) + I18N.get("imageSaveManager.writeBatch.statusLabel3") + total + "…");
            }

            @Override
            protected void done() {
                progress.dispose();
                try {
                    List<String> errs = get();
                    if (errs.isEmpty()) {
                        showInfo(total + I18N.get("imageSaveManager.writeBatch.showInfo"));
                    } else {
                        showError(I18N.get("imageSaveManager.writeBatch.showError1") + errs.size() + I18N.get("imageSaveManager.writeBatch.showError2")
                                + String.join(I18N.get("imageSaveManager.writeBatch.showError3"), errs) + I18N.get("imageSaveManager.writeBatch.showError4"));
                    }
                } catch (Exception ex) {
                    showError(I18N.get("imageSaveManager.writeBatch.exception.showError") + ex.getMessage());
                }
                // Passa a lista real de arquivos salvos para o callback
                if (onDone != null)
                    SwingUtilities.invokeLater(() -> onDone.accept(savedFiles));
            }
        }.execute();
    }

    private boolean hasPngQualityAction() {
        if (actionCardsSupplier == null) return false;
        return actionCardsSupplier.get().stream()
                .map(ActionCardPanel::getAction)
                .filter(a -> a instanceof ImageQualityAction && a.isEnabled())
                .map(a -> (ImageQualityAction) a)
                .anyMatch(a -> a.getSourceFormat() == ImageQualityAction.SourceFormat.PNG
                        && a.hasEffect());
    }

    /**
     * Retorna a primeira ImageQualityAction PNG ativa encontrada.
     * Só chame após hasPngQualityAction() retornar true.
     */
    private ImageQualityAction getPngQualityAction() {
        return actionCardsSupplier.get().stream()
                .map(ActionCardPanel::getAction)
                .filter(a -> a instanceof ImageQualityAction && a.isEnabled())
                .map(a -> (ImageQualityAction) a)
                .filter(a -> a.getSourceFormat() == ImageQualityAction.SourceFormat.PNG
                        && a.hasEffect())
                .findFirst()
                .orElseThrow();
    }


    // ── Helpers ────────────────────────────────────────────────────

    private BufferedImage prepareForFormat(BufferedImage img, String format) {
        if (!format.equals("jpg") && !format.equals("jpeg")) return img;
        if (img.getType() == BufferedImage.TYPE_INT_RGB)     return img;
        BufferedImage rgb = new BufferedImage(
                img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = rgb.createGraphics();
        g2.setColor(Color.WHITE);
        g2.fillRect(0, 0, rgb.getWidth(), rgb.getHeight());
        g2.drawImage(img, 0, 0, null);
        g2.dispose();
        return rgb;
    }

    private static String extensionOf(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot >= 0 ? filename.substring(dot + 1).toLowerCase() : "";
    }

    private static String baseName(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot >= 0 ? filename.substring(0, dot) : filename;
    }

    private static String canonicalQuietly(File f) {
        try { return f.getCanonicalPath(); } catch (Exception e) { return f.getAbsolutePath(); }
    }

    private void showInfo(String message) {
        JOptionPane.showMessageDialog(parent, message, I18N.get("imageSaveManager.showInfo.showMessageDialog.title"), JOptionPane.INFORMATION_MESSAGE);
    }

    private void showError(String message) {
        JOptionPane.showMessageDialog(parent, message, I18N.get("imageSaveManager.showError.showMessageDialog.title"), JOptionPane.ERROR_MESSAGE);
    }
    @Override
    public void onLanguageChanged(Locale newLocale) {

    }
}