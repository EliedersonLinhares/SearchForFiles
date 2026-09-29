package com.esl.searchforfiles.actions.imageEditor.actions.ImageQuality;


import com.esl.searchforfiles.actions.imageEditor.ImageEditAction;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.plugins.jpeg.JPEGImageWriteParam;
import javax.imageio.stream.ImageOutputStream;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.Iterator;

import com.esl.searchforfiles.localization.I18N;
import org.apache.commons.imaging.ImageFormats;
import org.apache.commons.imaging.Imaging;
import org.apache.commons.imaging.formats.png.PngImagingParameters;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

/**
 * Action de compressão adaptativa por formato.
 *
 * JPEG  → slider de qualidade 0–100 (com perda, via javax.imageio)
 * PNG   → slider de compressão zlib 0–9 (sem perda visual, via Commons Imaging)
 * Outros→ tratados como JPEG (fallback)
 *
 * O formato é detectado automaticamente a partir da extensão do arquivo
 * original, passada pelo frame via setSourceFormat().
 * Durante o preview (sem extensão conhecida) usa JPEG como padrão.
 */
public class ImageQualityAction extends ImageEditAction {

    public enum SourceFormat { JPEG, PNG, OTHER }

    // ── Estado ────────────────────────────────────────────────────
    private int          jpegQuality    = 85;   // 0–100
    private int          pngCompression = 6;    // 0–9  (0=sem compressão, 9=máxima)
    private SourceFormat sourceFormat   = SourceFormat.JPEG;

    public ImageQualityAction() {
        super(I18N.get("imageQualityAction.title"));
        syncParams();
    }

    // ── Getters / Setters ─────────────────────────────────────────
    public int          getJpegQuality()           { return jpegQuality; }
    public void         setJpegQuality(int v)      { jpegQuality    = clamp(v, 0, 100); syncParams(); }

    public int          getPngCompression()        { return pngCompression; }
    public void         setPngCompression(int v)   { pngCompression = clamp(v, 0, 9);   syncParams(); }

    public SourceFormat getSourceFormat()          { return sourceFormat; }
    public void         setSourceFormat(SourceFormat f) { sourceFormat = f; syncParams(); }

    /**
     * Detecta o formato a partir da extensão do arquivo e atualiza o estado.
     * Deve ser chamado pelo frame ao navegar entre imagens.
     */
    public void detectFormat(File file) {
        if (file == null) { sourceFormat = SourceFormat.JPEG; return; }
        String name = file.getName().toLowerCase();
        if (name.endsWith(".png"))
            sourceFormat = SourceFormat.PNG;
        else if (name.endsWith(".jpg") || name.endsWith(".jpeg"))
            sourceFormat = SourceFormat.JPEG;
        else
            sourceFormat = SourceFormat.OTHER;
        syncParams();
    }


    public boolean hasEffect() {
        return switch (sourceFormat) {
            case PNG   -> pngCompression != 0;   // 0 = sem compressão extra
            default    -> jpegQuality    < 100;
        };
    }

    private void syncParams() {
        setParam("formato", sourceFormat.name());
        setParam("qualidade JPEG", jpegQuality + "%");
        setParam("compressão PNG", pngCompression + "/9");
    }

    // ── Aplicação ─────────────────────────────────────────────────

    public BufferedImage apply(BufferedImage original) {
        if (!isEnabled() || original == null || !hasEffect()) return original;
        return switch (sourceFormat) {
            case PNG   -> applyPng(original);
            default    -> applyJpeg(original);
        };
    }

    // ── JPEG (javax.imageio) ──────────────────────────────────────

    private BufferedImage applyJpeg(BufferedImage original) {
        try {
            Iterator<ImageWriter> writers =
                    ImageIO.getImageWritersByFormatName("jpeg");
            if (!writers.hasNext()) return original;
            ImageWriter writer = writers.next();

            JPEGImageWriteParam params = new JPEGImageWriteParam(null);
            params.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            params.setCompressionQuality(jpegQuality / 100f);

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            try (ImageOutputStream ios = ImageIO.createImageOutputStream(baos)) {
                writer.setOutput(ios);
                writer.write(null, new IIOImage(toRGB(original), null, null), params);
            } finally {
                writer.dispose();
            }
            return ImageIO.read(new ByteArrayInputStream(baos.toByteArray()));
        } catch (IOException e) {
            return original;
        }
    }

    // ── PNG — escrita direta em arquivo ──────────────────────────────

    /**
     * Escreve o PNG diretamente no arquivo com o nível zlib configurado,
     * sem passar pelo ImageIO (que ignoraria o nível de compressão).
     *
     * Chamado pelo ImageSaveManager no lugar de ImageIO.write() quando
     * a action está ativa e o formato é PNG.
     *
     * @return true se gravou com sucesso, false em caso de erro.
     */
    public boolean writePngToFile(BufferedImage img, File dest) {
        try {
            byte[] pngBytes = buildPngBytes(img);
            try (FileOutputStream fos = new FileOutputStream(dest)) {
                fos.write(pngBytes);
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Gera os bytes PNG com o nível zlib configurado — usado tanto para
     * o preview (via apply()) quanto para o save direto (via writePngToFile()).
     */
    private byte[] buildPngBytes(BufferedImage original) throws IOException {
        boolean hasAlpha = original.getColorModel().hasAlpha();
        BufferedImage src = new BufferedImage(
                original.getWidth(), original.getHeight(),
                hasAlpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = src.createGraphics();
        g2.drawImage(original, 0, 0, null);
        g2.dispose();

        int w = src.getWidth(), h = src.getHeight();

        // ── 1. Raw pixels com filtro None (0x00) por linha ───────
        ByteArrayOutputStream rawData = new ByteArrayOutputStream(h * (1 + w * (hasAlpha ? 4 : 3)));
        for (int y = 0; y < h; y++) {
            rawData.write(0);   // filtro None
            for (int x = 0; x < w; x++) {
                int argb = src.getRGB(x, y);
                rawData.write((argb >> 16) & 0xFF);
                rawData.write((argb >>  8) & 0xFF);
                rawData.write( argb        & 0xFF);
                if (hasAlpha) rawData.write((argb >> 24) & 0xFF);
            }
        }

        // ── 2. Comprime com o nível zlib escolhido ────────────────
        Deflater deflater = new Deflater(pngCompression);
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        try (DeflaterOutputStream dos = new DeflaterOutputStream(compressed, deflater)) {
            dos.write(rawData.toByteArray());
        }
        deflater.end();

        // ── 3. Monta PNG válido: signature + IHDR + IDAT + IEND ──
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(png);
        out.write(new byte[]{(byte)0x89,0x50,0x4E,0x47,0x0D,0x0A,0x1A,0x0A});
        writeChunk(out, "IHDR", buildIHDR(w, h, hasAlpha ? 6 : 2));
        writeChunk(out, "IDAT", compressed.toByteArray());
        writeChunk(out, "IEND", new byte[0]);
        out.flush();
        return png.toByteArray();
    }

    /** apply() continua funcionando para o preview — lê os bytes gerados de volta. */
    private BufferedImage applyPng(BufferedImage original) {
        try {
            return ImageIO.read(new ByteArrayInputStream(buildPngBytes(original)));
        } catch (IOException e) {
            return original;
        }
    }

    /** Escreve um chunk PNG: length (4) + type (4) + data + CRC (4). */
    private static void writeChunk(DataOutputStream out, String type, byte[] data)
            throws IOException {
        out.writeInt(data.length);
        byte[] typeBytes = type.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        out.write(typeBytes);
        out.write(data);
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        crc.update(typeBytes);
        crc.update(data);
        out.writeInt((int) crc.getValue());
    }

    /** Monta os 13 bytes do chunk IHDR. */
    private static byte[] buildIHDR(int w, int h, int colorType) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(13);
        DataOutputStream d = new DataOutputStream(b);
        d.writeInt(w);
        d.writeInt(h);
        d.writeByte(8);          // bit depth
        d.writeByte(colorType);  // 2 = RGB, 6 = RGBA
        d.writeByte(0);          // compression method
        d.writeByte(0);          // filter method
        d.writeByte(0);          // interlace method
        return b.toByteArray();
    }

    // ── Helpers ───────────────────────────────────────────────────

    private static BufferedImage toRGB(BufferedImage src) {
        if (src.getType() == BufferedImage.TYPE_INT_RGB) return src;
        BufferedImage rgb = new BufferedImage(
                src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rgb.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, src.getWidth(), src.getHeight());
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return rgb;
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}

