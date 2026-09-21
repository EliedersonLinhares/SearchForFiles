package com.esl.searchforfiles.ui;

import com.esl.searchforfiles.configuration.UIConfig;

import javax.swing.*;
import java.awt.*;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;


public class BlockingDialog {

    private static final int MAX_LOG_LINES = 2000;

    private final JDialog dialog;
    private final JLabel messageLabel;
    private final JLabel subLabel;
    private final JTextArea logArea;

    private final Queue<String> pendingLines = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean flushScheduled = new AtomicBoolean(false);
    private int lineCount = 0; // acessado somente na EDT

    public BlockingDialog(Window owner, String message) {
        this(owner, message, null);
    }

    public BlockingDialog(Window owner, String message, String subMessage) {
        dialog = new JDialog(owner, message, Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE); // não fecha pelo X

        // ── Cabeçalho: mensagem principal + secundária ────────────
        messageLabel = new JLabel(message);
        messageLabel.setFont(UIConfig.FONT_DEFAULT_BOLD);
        messageLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        subLabel = new JLabel(subMessage != null ? subMessage : " ");
        subLabel.setFont(UIConfig.FONT_SMALL);
        subLabel.setForeground(Color.GRAY);
        subLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel header = new JPanel();
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
        header.add(messageLabel);
        header.add(Box.createVerticalStrut(4));
        header.add(subLabel);

        // ── Log (sempre visível, igual à indexação) ───────────────
        logArea = new JTextArea(18, 60);
        logArea.setEditable(false);
        logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));

        JScrollPane scroll = new JScrollPane(logArea);
        scroll.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_ALWAYS);

        // ── Barra de progresso indeterminada (no lugar do Cancelar)
        JProgressBar spinner = new JProgressBar();
        spinner.setIndeterminate(true);

        JPanel content = new JPanel(new BorderLayout(10, 10));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        content.add(header, BorderLayout.NORTH);
        content.add(scroll, BorderLayout.CENTER);
        content.add(spinner, BorderLayout.SOUTH);

        dialog.setContentPane(content);
        dialog.setSize(600, 300);
        dialog.setLocationRelativeTo(owner);
    }

    // ── API pública ───────────────────────────────────────────────

    /** Atualiza a mensagem principal e o título (thread-safe). */
    public void setMessage(String message) {
        SwingUtilities.invokeLater(() -> {
            messageLabel.setText(message);
            dialog.setTitle(message);
        });
    }

    /** Atualiza a mensagem secundária (thread-safe). */
    public void setSubMessage(String message) {
        SwingUtilities.invokeLater(() ->
                subLabel.setText(message != null ? message : " "));
    }

    /**
     * Adiciona uma linha ao log. Thread-safe.
     * As linhas vão para uma fila e são descarregadas em lote na EDT,
     * para não travar a interface com milhares de invokeLater.
     */
    public void appendLog(String line) {
        if (line == null) return;
        pendingLines.add(line);
        if (flushScheduled.compareAndSet(false, true)) {
            SwingUtilities.invokeLater(this::flushLog);
        }
    }

    /** Exibe o diálogo (modal para o usuário, não bloqueia o chamador). */
    public void show() {
        SwingUtilities.invokeLater(() -> dialog.setVisible(true));
    }

    /** Fecha o diálogo. Thread-safe. */
    public void hide() {
        SwingUtilities.invokeLater(() -> dialog.dispose());
    }

    public JDialog getDialog() { return dialog; }

    // ── Interno ───────────────────────────────────────────────────

    private void flushLog() {
        // Reseta ANTES de drenar: linhas que chegarem durante o loop agendam novo flush
        flushScheduled.set(false);

        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = pendingLines.poll()) != null) {
            lineCount++;
            if (lineCount <= MAX_LOG_LINES) {
                sb.append(line).append('\n');
            } else if (lineCount == MAX_LOG_LINES + 1) {
                sb.append("... (demais linhas omitidas)\n");
            }
        }
        if (sb.length() == 0) return;

        logArea.append(sb.toString());
        logArea.setCaretPosition(logArea.getDocument().getLength());
    }
}