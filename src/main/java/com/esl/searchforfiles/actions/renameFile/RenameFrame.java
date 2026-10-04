package com.esl.searchforfiles.actions.renameFile;


import com.esl.searchforfiles.configuration.UIConfig;
import com.esl.searchforfiles.localization.I18N;
import com.esl.searchforfiles.model.FileInfo;
import com.esl.searchforfiles.ui.ResultsPanel;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.List;

public class RenameFrame extends JFrame implements I18N.LanguageChangeListener{

    private final RenameMode mode;
    private final List<FileInfo> items;
    private final RenameTableModel tableModel;
    private final Set<String> usedTags = new LinkedHashSet<>();

    // Guarda o resultado de cada linha após a operação:
    // null  = ainda não processado
   // true  = renomeado com sucesso
   // false = falhou ou pulado
    private final Map<Integer, Boolean> rowResults = new LinkedHashMap<>();
    private volatile boolean cancelRename = false;
    private JTextField nameField;
    private JList<RenameTag> tagList;
    private JTable table;

    private final ResultsPanel resultsPanel;
    private boolean renamedActionPerformed = false;

    private Color normalColor = UIConfig.background();
    private Color hoverColor;
    private Color borderColor;


    public RenameFrame(Window owner, RenameMode mode, List<FileInfo> items, ResultsPanel resultsPanel) {
        super(mode.label + " — " + items.size() + I18N.get("renameFrame.title"));
        this.mode = mode;
        this.items = items;
        this.resultsPanel = resultsPanel;
        this.tableModel = new RenameTableModel(mode, items);

        if (owner != null) owner.setEnabled(false);

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(1400, 800);
        setMinimumSize(new Dimension(680, 420));
        setLocationRelativeTo(owner);
        setLayout(new BorderLayout());
        setResizable(false);
        setIconImages(UIConfig.IconsConfig(this));
        //refreshColors();

        // No construtor, após as inicializações:
        resultsPanel.getFileExplorerSwing()
                .getController()
                .setEditInProgress(true);   // ← suspende auto-refresh


        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                if (owner != null) owner.setEnabled(true);
                owner.toFront();

                // Libera flag E dispara refresh em um único ponto controlado
                resultsPanel.getFileExplorerSwing()
                        .getController()
                        .resumeAfterEdit();

                resultsPanel.exitRenameMode();
            }
        });


        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,
                buildLeftPanel(), buildRightPanel());
        split.setDividerLocation(280);
        split.setDividerSize(5);
        split.setResizeWeight(0.0);     // painel esquerdo fixo; direito expande
        split.setContinuousLayout(true);
        add(split, BorderLayout.CENTER);

        setVisible(true);
        renamedActionPerformed = false;

//        resultsPanel.getFileExplorerSwing().getThemeManager().addThemeChangeListener(() ->
//                SwingUtilities.invokeLater(this::refreshColors)
//        );
        I18N.addLanguageChangeListener(this);
    }
    private void refreshColors() {

        if(UIManager.getBoolean("laf.dark")){
            normalColor = UIConfig.DARK_NORMAL_COLOR;
            hoverColor  = UIConfig.DARK_HOVER_COLOR;
        }else {
            normalColor = UIConfig.LIGHT_NORMAL_COLOR;
            hoverColor  = UIConfig.LIGHT_HOVER_COLOR;
        }

        // borderColor geralmente pode vir direto do tema
        borderColor = Optional.ofNullable(UIConfig.accent())
                .orElse(UIConfig.SELECTED_BORDER);
    }
    // ── Painel esquerdo ────────────────────────────────────────────
    private JPanel buildLeftPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, 4));
        panel.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        // Campo de texto no topo
        nameField = new JTextField();
        nameField.setFont(UIConfig.FONT_DEFAULT);
        nameField.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(80, 80, 80)),
                BorderFactory.createEmptyBorder(4, 6, 4, 6)));

        nameField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                syncTable();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                syncTable();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                syncTable();
            }
        });

        // Label + campo numa faixa compacta no topo
        JPanel topArea = new JPanel(new BorderLayout(0, 2));
        topArea.setOpaque(false);

        topArea.add(sectionLabel(I18N.get("renameFrame.topArea.add.sectionLabel")), BorderLayout.NORTH);
        topArea.add(nameField, BorderLayout.CENTER);

        // Label tags imediatamente abaixo do campo (sem espaço extra)
        JPanel tagHeader = new JPanel(new BorderLayout());
        tagHeader.setOpaque(false);
        tagHeader.setBorder(BorderFactory.createEmptyBorder(4, 0, 2, 0));

        tagHeader.add(sectionLabel(I18N.get("renameFrame.tagHeader.add.sectionLabel")),
                BorderLayout.CENTER);

        // JList de tags
        DefaultListModel<RenameTag> listModel = new DefaultListModel<>();
        RenameTag.defaults().forEach(listModel::addElement);

        tagList = new JList<>(listModel);
        tagList.setFont(UIConfig.FONT_SMALL);
        tagList.setFixedCellHeight(28);
        tagList.setCellRenderer(new TagCellRenderer());
        tagList.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        tagList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                RenameTag tag = tagList.getSelectedValue();
                if (tag == null) return;
                insertAtCaret(tag.code);
                tagList.clearSelection();
                nameField.requestFocusInWindow();
            }
        });

        JScrollPane tagScroll = new JScrollPane(tagList);
        tagScroll.setBorder(BorderFactory.createLineBorder(new Color(70, 70, 70)));

        // Centro: label colada ao topo do scroll, sem gap extra
        JPanel centerArea = new JPanel(new BorderLayout(0, 0));
        centerArea.setOpaque(false);
        centerArea.add(tagHeader, BorderLayout.NORTH);
        centerArea.add(tagScroll, BorderLayout.CENTER);

        panel.add(topArea, BorderLayout.NORTH);
        panel.add(centerArea, BorderLayout.CENTER);

        // Botões inferiores
        JPanel btnRow = new JPanel(new GridLayout(1, 2, 6, 0));
        btnRow.setOpaque(false);
        btnRow.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));

        JButton renameBtn  = UIConfig.makeHighlightedMediumBtn(I18N.get("renameFrame.renameBtn"), I18N.get("renameFrame.renameBtn.tooltiptext"),135,35);
        renameBtn.addActionListener(e -> onRename());

        JButton closeBtn = makeBtn(I18N.get("renameFrame.closeBtn"));
        closeBtn.addActionListener(e -> dispose());

        btnRow.add(renameBtn);
        btnRow.add(closeBtn);
        panel.add(btnRow, BorderLayout.SOUTH);

        return panel;
    }

    private JPanel buildRightPanel() {
        JPanel panel = new JPanel(new BorderLayout());

        ThumbnailCellRenderer thumbRenderer = new ThumbnailCellRenderer();

        table = new JTable(tableModel);
        table.setRowHeight(ThumbnailCellRenderer.ROW_HEIGHT);
        table.setFont(UIConfig.FONT_SMALL);
        table.setSelectionBackground(UIConfig.SELECTED_COLOR);
        table.setShowHorizontalLines(true);
        table.setShowVerticalLines(false);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_ALL_COLUMNS);

        // Cabeçalho
        table.getTableHeader().setBackground(UIConfig.background());
        table.getTableHeader().setFont(UIConfig.FONT_SMALL);
        table.getTableHeader().setBorder(BorderFactory.createLineBorder(normalColor));
        table.getTableHeader().setReorderingAllowed(false);

        // Coluna de thumbnail (FILES)
        if (mode == RenameMode.FILES) {
            int colW = ThumbnailCellRenderer.THUMB_SIZE + 12;
            table.getColumnModel().getColumn(0).setCellRenderer(thumbRenderer);
            table.getColumnModel().getColumn(0).setMinWidth(colW);
            table.getColumnModel().getColumn(0).setMaxWidth(colW);
            table.getColumnModel().getColumn(0).setPreferredWidth(colW);
        }

        // Colunas de dados com peso igual
        if (mode == RenameMode.FILES) {
            table.getColumnModel().getColumn(1).setPreferredWidth(220);
            table.getColumnModel().getColumn(2).setPreferredWidth(220);
            table.getColumnModel().getColumn(3).setPreferredWidth(220);
        } else {
            table.getColumnModel().getColumn(0).setPreferredWidth(220);
            table.getColumnModel().getColumn(1).setPreferredWidth(220);
            table.getColumnModel().getColumn(2).setPreferredWidth(220);
        }

        // Renderers de resultado — aplicados após a operação de renomeação
        ResultCellRenderer  resultRenderer  = new ResultCellRenderer();
        CompositeNameRenderer nameRenderer  = new CompositeNameRenderer();

        if (mode == RenameMode.FILES) {
            // col 0 = thumb (já configurado acima)
            table.getColumnModel().getColumn(1).setCellRenderer(resultRenderer);  // nome atual
            table.getColumnModel().getColumn(2).setCellRenderer(nameRenderer);    // novo nome
            table.getColumnModel().getColumn(3).setCellRenderer(resultRenderer);  // caminho
        } else {
            table.getColumnModel().getColumn(0).setCellRenderer(resultRenderer);  // nome atual
            table.getColumnModel().getColumn(1).setCellRenderer(nameRenderer);    // novo nome
            table.getColumnModel().getColumn(2).setCellRenderer(resultRenderer);  // caminho
        }

        // Drag & drop para reordenar linhas
        new TableRowDragHandler(table, tableModel);

        JScrollPane scroll = new JScrollPane(table);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(12);

        panel.add(scroll, BorderLayout.CENTER);
        return panel;
    }

    // ── Lógica ─────────────────────────────────────────────────────

    /**
     * Sincroniza a tabela com o texto atual do campo.
     */

    private void syncTable() {
        recalcUsedTags();
        tableModel.setNamePattern(nameField.getText());
        tagList.repaint(); // força re-render do TagCellRenderer
    }


    private void recalcUsedTags() {
        usedTags.clear();
        String text = nameField.getText();
        DefaultListModel<RenameTag> lm =
                (DefaultListModel<RenameTag>) tagList.getModel();
        for (int i = 0; i < lm.getSize(); i++) {
            String code = lm.getElementAt(i).code;
            if (text.contains(code)) usedTags.add(code);
        }
    }

    /**
     * Insere o código da tag na posição do cursor do nameField.
     */

    private void insertAtCaret(String code) {
        if (usedTags.contains(code)) return; // já em uso, ignora

        int pos = nameField.getCaretPosition();
        String current = nameField.getText();
        String updated = current.substring(0, pos) + code + current.substring(pos);
        nameField.setText(updated);
        nameField.setCaretPosition(pos + code.length());
        // syncTable() será chamado pelo DocumentListener automaticamente
    }



    private void onRename() {
        if (nameField.getText().isBlank()) {
            JOptionPane.showMessageDialog(this,
                    I18N.get("renameFrame.onRename.nameField.isBlank.showMessageDialog"),
                    I18N.get("renameFrame.onRename.nameField.isBlank.showMessageDialog.title"), JOptionPane.WARNING_MESSAGE);
            return;
        }

        // Monta prévia completa para confirmação
        List<FileInfo> items    = tableModel.getItems();
        List<String>   previews = new ArrayList<>();
        for (int i = 0; i < items.size(); i++)
            previews.add(tableModel.previewName(i));

        // Verifica se algum novo nome ficou em branco
        long blanks = previews.stream().filter(String::isBlank).count();
        if (blanks > 0) {
            JOptionPane.showMessageDialog(this,
                    blanks + I18N.get("renameFrame.onRename.nameField.blanks.showMessageDialog"),
                    I18N.get("renameFrame.onRename.nameField.isBlank.showMessageDialog.title"), JOptionPane.WARNING_MESSAGE);
            return;
        }

        int opt = JOptionPane.showConfirmDialog(this,
                I18N.get("renameFrame.opt.showConfirmDialog1") + items.size() + " " + I18N.get("renameFrame.opt.showConfirmDialog2"),
                I18N.get("renameFrame.opt.showConfirmDialog.title"),
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE);
        if (opt != JOptionPane.YES_OPTION) return;

        // Limpa resultados anteriores e inicia worker
        rowResults.clear();
        table.repaint();
        executeRename(items, previews);
    }


    // ═══════════════════════════════════════════════════════════════════
// executeRename() — NOVO
// SwingWorker que processa cada item sequencialmente,
// publicando o resultado de cada linha para a EDT em tempo real.
// ═══════════════════════════════════════════════════════════════════
    private void executeRename(List<FileInfo> items, List<String> newNames) {


        // Abordagem mais segura: desabilita todos os botões do painel sul
        JPanel leftPanel = (JPanel) ((JSplitPane) getContentPane()
                .getComponent(0)).getLeftComponent();
        JPanel btnRow = (JPanel) ((BorderLayout) leftPanel.getLayout())
                .getLayoutComponent(BorderLayout.SOUTH);
        Arrays.stream(btnRow.getComponents()).forEach(c -> c.setEnabled(false));

        // Callback para conflito — precisa rodar na EDT e bloquear o worker
        // Usamos um array de 1 elemento para passar o resultado entre threads
        new SwingWorker<Void, int[]>() {
            @Override
            protected Void doInBackground() {
                for (int i = 0; i < items.size(); i++) {
                    FileInfo fi      = items.get(i);
                    String   newName = newNames.get(i);
                    boolean  ok      = renameItem(fi, newName, i);
                    publish(new int[]{i, ok ? 1 : 0});
                }
                return null;
            }

            @Override
            protected void process(List<int[]> chunks) {
                for (int[] chunk : chunks) {
                    int  row    = chunk[0];
                    boolean ok  = chunk[1] == 1;
                    rowResults.put(row, ok);
                    // Repinta apenas a linha processada
                    table.repaint(table.getCellRect(row, 0, true)
                            .union(table.getCellRect(row,
                                    table.getColumnCount() - 1, true)));
                }
            }

            @Override
            protected void done() {
                Arrays.stream(btnRow.getComponents()).forEach(c -> c.setEnabled(true));

                long success = rowResults.values().stream().filter(v -> v).count();
                long failed  = rowResults.values().stream().filter(v -> !v).count();

                String msg = "✅ " + success + I18N.get("renameFrame.executeRename.onDone.msg");
                if (failed > 0) msg += "\n⚠️ " + failed + I18N.get("renameFrame.executeRename.onDone.failed.msg");
                JOptionPane.showMessageDialog(RenameFrame.this, msg,
                        "Resultado", JOptionPane.INFORMATION_MESSAGE);
                renamedActionPerformed = true;
            }
        }.execute();
    }


    // ═══════════════════════════════════════════════════════════════════
// renameItem() — NOVO
// Executa a renomeação de um único item.
// Lida com conflitos perguntando ao usuário na EDT (via invokeAndWait).
// Retorna true se renomeado com sucesso, false se pulado/falhou.
// ═══════════════════════════════════════════════════════════════════
    private boolean renameItem(FileInfo fi, String newName, int rowIndex) {
        try {
            Path source = Paths.get(fi.getPath());
            Path dest   = source.resolveSibling(newName);

            // Sem mudança real — pula silenciosamente
            if (source.equals(dest)) return true;

            if (Files.exists(dest)) {
                // Conflito — pergunta ao usuário na EDT e aguarda resposta
                int[] answer = {-1}; // 0=sobrescrever, 1=pular, 2=cancelar tudo
                try {
                    SwingUtilities.invokeAndWait(() ->
                            answer[0] = showConflictDialog(fi.getName(), newName));
                } catch (Exception e) {
                    return false;
                }

                switch (answer[0]) {
                    case 0 -> { /* sobrescrever — continua abaixo */ }
                    case 1 -> { return false; } // pular este item
                    case 2 -> { cancelAll();   return false; }
                    default -> { return false; }
                }
            }

            Files.move(source, dest, StandardCopyOption.REPLACE_EXISTING);
            // Atualiza o path no FileInfo para refletir o novo nome
            fi.setPath(dest.toString());
            fi.setName(newName);
            return true;

        } catch (IOException e) {
            System.err.println("Erro ao renomear " + fi.getName()
                    + " → " + newName + ": " + e.getMessage());
            return false;
        }
    }


    // ═══════════════════════════════════════════════════════════════════
// showConflictDialog() — NOVO
// Exibido na EDT quando o nome de destino já existe.
// Retorna: 0=sobrescrever, 1=pular, 2=cancelar tudo.
// ═══════════════════════════════════════════════════════════════════
    private int showConflictDialog(String originalName, String newName) {
        String msg = I18N.get("renameFrame.showConflictDialog.msg1") + newName + I18N.get("renameFrame.showConflictDialog.msg2")
                + I18N.get("renameFrame.showConflictDialog.msg3") + originalName + "\n"
                + I18N.get("renameFrame.showConflictDialog.msg4") + newName + "\n\n"
                + I18N.get("renameFrame.showConflictDialog.msg5");

        String[] options = {I18N.get("renameFrame.options1"), I18N.get("renameFrame.options2"), I18N.get("renameFrame.options3")};
        int choice = JOptionPane.showOptionDialog(
                RenameFrame.this, msg, I18N.get("renameFrame.showConflictDialog.showOptionDialog.title"),
                JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE,
                null, options, options[1]); // padrão = "Pular este"

        return choice < 0 ? 1 : choice; // fechar = pular
    }


    private void cancelAll() { cancelRename = true; }


    // ── Helpers ────────────────────────────────────────────────────
    private JLabel sectionLabel(String text) {
        JLabel lbl = new JLabel(text);
        lbl.setFont(UIConfig.FONT_SMALL);
        lbl.setBorder(BorderFactory.createEmptyBorder(4, 0, 2, 0));
        return lbl;
    }

    private JButton makeBtn(String text) {
        JButton btn = new JButton(text);
        btn.setFont(UIConfig.FONT_DEFAULT_BOLD);
        btn.putClientProperty("JButton.buttonType", "roundRect");
        btn.setFocusPainted(false);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return btn;
    }

    @Override
    public void onLanguageChanged(Locale newLocale) {

    }

    // ── Cell renderers internos ────────────────────────────────────

    /**
     * Renderiza cada tag com seu código em destaque.
     */

    private class TagCellRenderer extends DefaultListCellRenderer {

        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value,
                                                      int index, boolean isSelected, boolean cellHasFocus) {

            super.getListCellRendererComponent(list, value, index,
                    isSelected, cellHasFocus);

            if (!(value instanceof RenameTag tag)) return this;

            boolean inUse = usedTags.contains(tag.code);

            if (isSelected) {
                setBackground(UIConfig.SELECTED_COLOR);
            } else if (inUse) {
                setBackground(UIConfig.success());
            } else {
                setBackground(normalColor);
            }

            setFont(inUse ? UIConfig.FONT_DEFAULT_BOLD : UIConfig.FONT_DEFAULT);

            setBorder(BorderFactory.createLineBorder(isSelected ? UIConfig.SELECTED_COLOR : normalColor));

            // Cursor de bloqueio quando a tag já está em uso
            setCursor(inUse
                    ? Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR)
                    : Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

            return this;
        }
    }


    // ═══════════════════════════════════════════════════════════════════
// ResultCellRenderer — NOVO (classe interna de RenameFrame)
// Colore as linhas da tabela conforme o resultado:
//   verde  = sucesso
//   vermelho = falha
//   normal = ainda não processado
// Aplica-se a TODAS as colunas exceto a de thumbnail.
// ═══════════════════════════════════════════════════════════════════
    private class ResultCellRenderer extends DefaultTableCellRenderer {

        @Override
        public Component getTableCellRendererComponent(JTable t, Object value,
                                                       boolean isSelected, boolean hasFocus, int row, int col) {

            super.getTableCellRendererComponent(t, value, isSelected,
                    hasFocus, row, col);

            Boolean result = rowResults.get(row);

            if (result == null) {
                // Ainda não processado — visual padrão
                setBackground(isSelected
                        ? UIConfig.SELECTED_COLOR  //UIManager.getColor("Component.accentColor")// new Color(50, 80, 130)
                        : normalColor);

            } else if (result) {
                // Sucesso — fundo verde escuro
                setBackground(isSelected
                        ? UIConfig.SELECTED_COLOR
                        : UIConfig.success());
            } else {
                // Falha — fundo vermelho escuro
                setBackground(isSelected
                        ? UIConfig.SELECTED_COLOR
                        : UIConfig.error());
            }
            setFont(isSelected ? UIConfig.FONT_DEFAULT_BOLD : UIConfig.FONT_DEFAULT);
            setBorder(BorderFactory.createLineBorder(isSelected ? UIConfig.SELECTED_COLOR : normalColor));

            return this;
        }
    }


    // ═══════════════════════════════════════════════════════════════════
// CompositeNameRenderer — NOVO (classe interna)
// Na coluna "Novo nome": verde quando não processado (prévia),
// herda a cor de resultado (verde/vermelho) após processamento.
// ═══════════════════════════════════════════════════════════════════
    private class CompositeNameRenderer extends DefaultTableCellRenderer {

        @Override
        public Component getTableCellRendererComponent(JTable t, Object value,
                                                       boolean isSelected, boolean hasFocus, int row, int col) {

            super.getTableCellRendererComponent(t, value, isSelected,
                    hasFocus, row, col);

            Boolean result = rowResults.get(row);

            if (result == null) {
                // Ainda não processado — texto verde (prévia)
                setBackground(isSelected
                        ? UIConfig.SELECTED_COLOR
                        : normalColor);
            } else if (result) {
                setBackground(isSelected
                        ? UIConfig.SELECTED_COLOR
                        : UIConfig.success());
            } else {
                setBackground(isSelected
                        ? UIConfig.SELECTED_COLOR
                        : UIConfig.error());

            }
;
            setFont(isSelected ? UIConfig.FONT_DEFAULT_BOLD : UIConfig.FONT_DEFAULT);
            setBorder(BorderFactory.createLineBorder(isSelected ? UIConfig.SELECTED_COLOR : normalColor));
            return this;
        }
    }
}