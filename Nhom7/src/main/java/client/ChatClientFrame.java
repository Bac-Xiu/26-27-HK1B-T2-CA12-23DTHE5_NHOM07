package client;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.border.MatteBorder;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ChatClientFrame extends JFrame implements ChatClientCore.ClientListener {
    private final ChatClientCore core;

    // Lưu tông màu riêng cho từng cuộc trò chuyện (DM:user hoặc GRP:groupId)
    private final Map<String, String> conversationThemes = new HashMap<>();
    private static final String THEME_DEFAULT = "Mặc định";
    private static final String THEME_GALAXY = "Galaxy (Nam)";
    private static final String THEME_PINK = "Hồng (Nữ)";

    // Bảng màu chung cho cột trái
    private static final Color BG_MAIN = new Color(240, 242, 245);
    private static final Color BG_WHITE = Color.WHITE;
    private static final Color BG_SELECTED = new Color(231, 243, 255);
    private static final Color COLOR_PRIMARY = new Color(0, 132, 255);
    private static final Color COLOR_SECONDARY = new Color(228, 230, 235);
    private static final Color COLOR_TEXT_DARK = new Color(5, 5, 5);
    private static final Color COLOR_TEXT_MUTED = new Color(101, 103, 107);
    private static final Color COLOR_BORDER = new Color(228, 230, 235);
    private static final Color COLOR_ONLINE = new Color(49, 162, 76);
    private static final Color COLOR_OFFLINE = new Color(156, 163, 175);

    private static final Font FONT_BOLD = new Font("Segoe UI", Font.BOLD, 13);
    private static final Font FONT_REGULAR = new Font("Segoe UI", Font.PLAIN, 14);
    private static final Font FONT_HEADER = new Font("Segoe UI", Font.BOLD, 15);
    private static final Font FONT_SUB = new Font("Segoe UI", Font.PLAIN, 12);
    private static final Font FONT_TIME = new Font("Segoe UI", Font.PLAIN, 11);

    // Regex tách dòng tin nhắn: [21:23:44] Người gửi: Nội dung
    private static final Pattern MSG_PATTERN = Pattern.compile("^\\[([^\\]]+)]\\s+([^:]+):\\s*(.*)$", Pattern.DOTALL);
    // Regex tách tin nhắn nhận tệp để hiển thị dạng File Card bấm mở được
    private static final Pattern FILE_RECV_PATTERN = Pattern.compile("^\\[Đã nhận tệp]\\s+(.+?)\\s*\\(([^)]+)\\)\\s*->\\s*(.+)$");
    private static final String INPUT_PLACEHOLDER = "Nhập tin nhắn mã hóa...";

    private final DefaultListModel<String> contactListModel = new DefaultListModel<>();
    private final JList<String> contactList = new JList<>(contactListModel);

    private final DefaultListModel<String> groupListModel = new DefaultListModel<>();
    private final JList<String> groupList = new JList<>(groupListModel);

    // Các thành phần khung phải cần đổi màu theo theme
    private JPanel rightPanel;
    private JPanel headerPanel;
    private JPanel chatListContainer;
    private JScrollPane chatScroll;
    private JPanel inputPanel;
    private JButton btnFile;
    private JButton btnSend;
    private JButton btnOpenFiles;
    private JComboBox<String> cbTheme;
    private boolean updatingThemeBox = false;
    private boolean showingPlaceholder = false;

    private final AvatarLabel lblHeaderAvatar = new AvatarLabel("?", COLOR_PRIMARY, 38, false);
    private final JLabel lblActiveChat = new JLabel("Chọn bạn bè hoặc nhóm để bắt đầu chat");
    private final JLabel lblChatSubtitle = new JLabel("Mã hóa đầu cuối: TLS + RSA-2048 + AES-256-GCM");
    private final JTextField txtInput = new JTextField();

    private String activeConvId = null; // "DM:user" hoặc "GRP:groupId"
    private String activeTheme = THEME_DEFAULT;
    private boolean authenticated = false;

    public ChatClientFrame() {
        super("E2EE Chat Client (TLS + RSA-2048 + AES-256-GCM)");
        this.core = new ChatClientCore(this);
        initUI();
        setSize(1060, 680);
        setMinimumSize(new Dimension(860, 560));
        setLocationRelativeTo(null);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                core.disconnect();
            }
        });
    }

    private void initUI() {
        JPanel root = new JPanel(new BorderLayout(12, 12));
        root.setBackground(BG_MAIN);
        root.setBorder(new EmptyBorder(12, 12, 12, 12));
        setContentPane(root);

        // ================= CỘT TRÁI: DANH BẠ & NHÓM =================
        JPanel leftPanel = new JPanel(new GridLayout(2, 1, 0, 12));
        leftPanel.setOpaque(false);
        leftPanel.setPreferredSize(new Dimension(290, 0));

        // Panel Danh bạ
        JPanel contactPanel = createCardPanel("Đoạn chat (1-1)");
        contactList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        contactList.setCellRenderer(new ContactCellRenderer());
        contactList.setFixedCellHeight(56);
        contactList.setBackground(BG_WHITE);
        contactList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && contactList.getSelectedValue() != null) {
                groupList.clearSelection();
                String entry = contactList.getSelectedValue();
                String peer = extractUsername(entry);
                boolean isOnline = entry.toUpperCase().contains("ONLINE");
                lblHeaderAvatar.setLetter(peer);
                lblHeaderAvatar.setShowOnlineDot(isOnline);
                openConversation("DM:" + peer, peer, "Chat 1-1 bảo mật E2EE" + (isOnline ? " • Đang hoạt động" : " • Ngoại tuyến"));
            }
        });
        JScrollPane contactScroll = new JScrollPane(contactList);
        contactScroll.setBorder(BorderFactory.createEmptyBorder());
        contactPanel.add(contactScroll, BorderLayout.CENTER);

        JPanel contactBtns = new JPanel(new GridLayout(1, 2, 6, 0));
        contactBtns.setOpaque(false);
        contactBtns.setBorder(new EmptyBorder(8, 0, 0, 0));
        JButton btnAddContact = createStyledButton("+ Thêm bạn", true);
        JButton btnFingerprint = createStyledButton("Vân tay khóa", false);
        btnAddContact.addActionListener(e -> actionAddContact());
        btnFingerprint.addActionListener(e -> actionShowFingerprint());
        contactBtns.add(btnAddContact);
        contactBtns.add(btnFingerprint);
        contactPanel.add(contactBtns, BorderLayout.SOUTH);

        // Panel Nhóm
        JPanel groupPanel = createCardPanel("Nhóm Chat E2EE");
        groupList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        groupList.setCellRenderer(new GroupCellRenderer());
        groupList.setFixedCellHeight(48);
        groupList.setBackground(BG_WHITE);
        groupList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && groupList.getSelectedValue() != null) {
                contactList.clearSelection();
                String groupId = groupList.getSelectedValue();
                List<String> members = core.getGroupManager().getGroupMembers(groupId);
                lblHeaderAvatar.setLetter("#");
                lblHeaderAvatar.setShowOnlineDot(false);
                openConversation("GRP:" + groupId, groupId,
                        "Nhóm E2EE • " + String.join(", ", members));
            }
        });
        JScrollPane groupScroll = new JScrollPane(groupList);
        groupScroll.setBorder(BorderFactory.createEmptyBorder());
        groupPanel.add(groupScroll, BorderLayout.CENTER);

        JPanel groupBtns = new JPanel(new GridLayout(1, 2, 6, 0));
        groupBtns.setOpaque(false);
        groupBtns.setBorder(new EmptyBorder(8, 0, 0, 0));
        JButton btnCreateGroup = createStyledButton("+ Tạo nhóm", true);
        JButton btnKickMember = createStyledButton("Xóa TV", false);
        btnCreateGroup.addActionListener(e -> actionCreateGroup());
        btnKickMember.addActionListener(e -> actionRemoveMember());
        groupBtns.add(btnCreateGroup);
        groupBtns.add(btnKickMember);
        groupPanel.add(groupBtns, BorderLayout.SOUTH);

        leftPanel.add(contactPanel);
        leftPanel.add(groupPanel);
        root.add(leftPanel, BorderLayout.WEST);

        // ================= CỘT PHẢI: KHUNG HỘI THOẠI MESSENGER =================
        rightPanel = new JPanel(new BorderLayout(0, 0));
        rightPanel.setBackground(BG_WHITE);
        rightPanel.setBorder(new LineBorder(COLOR_BORDER, 1, true));

        // Header khung chat
        headerPanel = new JPanel(new BorderLayout(12, 0));
        headerPanel.setBackground(BG_WHITE);
        headerPanel.setBorder(BorderFactory.createCompoundBorder(
                new MatteBorder(0, 0, 1, 0, COLOR_BORDER),
                new EmptyBorder(10, 16, 10, 16)
        ));

        JPanel leftHeader = new JPanel(new BorderLayout(10, 0));
        leftHeader.setOpaque(false);
        leftHeader.add(lblHeaderAvatar, BorderLayout.WEST);

        JPanel titleBox = new JPanel(new GridLayout(2, 1, 0, 1));
        titleBox.setOpaque(false);
        lblActiveChat.setFont(FONT_HEADER);
        lblActiveChat.setForeground(COLOR_TEXT_DARK);
        lblChatSubtitle.setFont(FONT_SUB);
        lblChatSubtitle.setForeground(COLOR_TEXT_MUTED);
        titleBox.add(lblActiveChat);
        titleBox.add(lblChatSubtitle);
        leftHeader.add(titleBox, BorderLayout.CENTER);

        btnOpenFiles = createStyledButton("Mở tệp", false);
        btnOpenFiles.setPreferredSize(new Dimension(78, 30));
        btnOpenFiles.setToolTipText("Mở thư mục received_files để xem tệp đã nhận");
        btnOpenFiles.addActionListener(e -> actionOpenReceivedFolder());

        cbTheme = new JComboBox<>(new String[]{THEME_DEFAULT, THEME_GALAXY, THEME_PINK});
        cbTheme.setFont(FONT_SUB);
        cbTheme.setFocusable(false);
        cbTheme.setPreferredSize(new Dimension(126, 30));
        cbTheme.addActionListener(e -> {
            if (updatingThemeBox) return;
            String selectedTheme = (String) cbTheme.getSelectedItem();
            if (activeConvId != null && selectedTheme != null) {
                conversationThemes.put(activeConvId, selectedTheme);
            }
            applyChatTheme(selectedTheme != null ? selectedTheme : THEME_DEFAULT);
        });

        JPanel rightHeader = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
        rightHeader.setOpaque(false);
        rightHeader.add(btnOpenFiles);
        rightHeader.add(cbTheme);

        headerPanel.add(leftHeader, BorderLayout.CENTER);
        headerPanel.add(rightHeader, BorderLayout.EAST);
        rightPanel.add(headerPanel, BorderLayout.NORTH);

        // Khu vực bong bóng chat
        chatListContainer = new JPanel();
        chatListContainer.setLayout(new BoxLayout(chatListContainer, BoxLayout.Y_AXIS));
        chatListContainer.setBorder(new EmptyBorder(12, 16, 12, 16));

        chatScroll = new JScrollPane(chatListContainer);
        chatScroll.setBorder(BorderFactory.createEmptyBorder());
        chatScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        chatScroll.getVerticalScrollBar().setUnitIncrement(16);
        rightPanel.add(chatScroll, BorderLayout.CENTER);

        // Khu vực nhập tin nhắn (có Placeholder)
        inputPanel = new JPanel(new BorderLayout(8, 0));
        inputPanel.setBorder(BorderFactory.createCompoundBorder(
                new MatteBorder(1, 0, 0, 0, COLOR_BORDER),
                new EmptyBorder(10, 14, 10, 14)
        ));

        txtInput.setFont(FONT_REGULAR);
        setPlaceholder();
        txtInput.addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
                if (showingPlaceholder) {
                    txtInput.setText("");
                    txtInput.setForeground(getInputTextColor());
                    showingPlaceholder = false;
                }
            }

            @Override
            public void focusLost(FocusEvent e) {
                if (txtInput.getText().trim().isEmpty()) {
                    setPlaceholder();
                }
            }
        });
        txtInput.addActionListener(e -> actionSendMessage());

        btnFile = createStyledButton("Gửi tệp", false);
        btnSend = createStyledButton("Gửi", true);
        btnFile.setPreferredSize(new Dimension(84, 36));
        btnSend.setPreferredSize(new Dimension(74, 36));
        btnFile.addActionListener(e -> actionSendFile());
        btnSend.addActionListener(e -> actionSendMessage());

        JPanel actionBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        actionBtns.setOpaque(false);
        actionBtns.add(btnFile);
        actionBtns.add(btnSend);

        inputPanel.add(txtInput, BorderLayout.CENTER);
        inputPanel.add(actionBtns, BorderLayout.EAST);
        rightPanel.add(inputPanel, BorderLayout.SOUTH);

        root.add(rightPanel, BorderLayout.CENTER);

        applyChatTheme(THEME_DEFAULT);
    }

    private Color getInputTextColor() {
        if (THEME_GALAXY.equals(activeTheme)) return new Color(248, 250, 252);
        if (THEME_PINK.equals(activeTheme)) return new Color(136, 19, 55);
        return COLOR_TEXT_DARK;
    }

    private void setPlaceholder() {
        showingPlaceholder = true;
        txtInput.setText(INPUT_PLACEHOLDER);
        txtInput.setForeground(new Color(148, 163, 184));
    }

    private void applyChatTheme(String theme) {
        activeTheme = theme;
        if (THEME_GALAXY.equals(theme)) {
            Color galaxyBg = new Color(15, 23, 42);
            Color galaxyHeader = new Color(30, 27, 75);
            Color galaxyInputBg = new Color(30, 41, 59);
            Color galaxyAccent = new Color(99, 102, 241);
            Color galaxyBorder = new Color(67, 56, 202);
            Color galaxyText = new Color(248, 250, 252);
            Color galaxySub = new Color(165, 180, 252);

            rightPanel.setBorder(new LineBorder(galaxyBorder, 1, true));
            headerPanel.setBackground(galaxyHeader);
            headerPanel.setBorder(BorderFactory.createCompoundBorder(
                    new MatteBorder(0, 0, 1, 0, galaxyBorder),
                    new EmptyBorder(10, 16, 10, 16)
            ));
            lblHeaderAvatar.setBgColor(galaxyAccent);
            lblActiveChat.setForeground(galaxyText);
            lblChatSubtitle.setForeground(galaxySub);

            chatListContainer.setBackground(galaxyBg);
            chatScroll.getViewport().setBackground(galaxyBg);

            inputPanel.setBackground(galaxyHeader);
            inputPanel.setBorder(BorderFactory.createCompoundBorder(
                    new MatteBorder(1, 0, 0, 0, galaxyBorder),
                    new EmptyBorder(10, 14, 10, 14)
            ));
            txtInput.setBackground(galaxyInputBg);
            txtInput.setCaretColor(galaxyText);
            txtInput.setBorder(BorderFactory.createCompoundBorder(
                    new LineBorder(galaxyBorder, 1, true),
                    new EmptyBorder(8, 12, 8, 12)
            ));

            btnSend.setBackground(galaxyAccent);
            btnSend.setForeground(Color.WHITE);
            btnFile.setBackground(new Color(51, 65, 85));
            btnFile.setForeground(galaxyText);
            btnOpenFiles.setBackground(new Color(51, 65, 85));
            btnOpenFiles.setForeground(galaxyText);

        } else if (THEME_PINK.equals(theme)) {
            Color pinkBg = new Color(255, 241, 242);
            Color pinkHeader = new Color(255, 228, 230);
            Color pinkAccent = new Color(236, 72, 153);
            Color pinkBorder = new Color(251, 207, 232);
            Color pinkText = new Color(136, 19, 55);
            Color pinkSub = new Color(190, 24, 93);

            rightPanel.setBorder(new LineBorder(pinkBorder, 1, true));
            headerPanel.setBackground(pinkHeader);
            headerPanel.setBorder(BorderFactory.createCompoundBorder(
                    new MatteBorder(0, 0, 1, 0, pinkBorder),
                    new EmptyBorder(10, 16, 10, 16)
            ));
            lblHeaderAvatar.setBgColor(pinkAccent);
            lblActiveChat.setForeground(pinkText);
            lblChatSubtitle.setForeground(pinkSub);

            chatListContainer.setBackground(pinkBg);
            chatScroll.getViewport().setBackground(pinkBg);

            inputPanel.setBackground(pinkHeader);
            inputPanel.setBorder(BorderFactory.createCompoundBorder(
                    new MatteBorder(1, 0, 0, 0, pinkBorder),
                    new EmptyBorder(10, 14, 10, 14)
            ));
            txtInput.setBackground(Color.WHITE);
            txtInput.setCaretColor(pinkText);
            txtInput.setBorder(BorderFactory.createCompoundBorder(
                    new LineBorder(pinkAccent, 1, true),
                    new EmptyBorder(8, 12, 8, 12)
            ));

            btnSend.setBackground(pinkAccent);
            btnSend.setForeground(Color.WHITE);
            btnFile.setBackground(new Color(252, 231, 243));
            btnFile.setForeground(pinkText);
            btnOpenFiles.setBackground(new Color(252, 231, 243));
            btnOpenFiles.setForeground(pinkText);

        } else {
            rightPanel.setBorder(new LineBorder(COLOR_BORDER, 1, true));
            headerPanel.setBackground(BG_WHITE);
            headerPanel.setBorder(BorderFactory.createCompoundBorder(
                    new MatteBorder(0, 0, 1, 0, COLOR_BORDER),
                    new EmptyBorder(10, 16, 10, 16)
            ));
            lblHeaderAvatar.setBgColor(COLOR_PRIMARY);
            lblActiveChat.setForeground(COLOR_TEXT_DARK);
            lblChatSubtitle.setForeground(COLOR_TEXT_MUTED);

            chatListContainer.setBackground(BG_WHITE);
            chatScroll.getViewport().setBackground(BG_WHITE);

            inputPanel.setBackground(BG_WHITE);
            inputPanel.setBorder(BorderFactory.createCompoundBorder(
                    new MatteBorder(1, 0, 0, 0, COLOR_BORDER),
                    new EmptyBorder(10, 14, 10, 14)
            ));
            txtInput.setBackground(new Color(240, 242, 245));
            txtInput.setCaretColor(COLOR_TEXT_DARK);
            txtInput.setBorder(BorderFactory.createCompoundBorder(
                    new LineBorder(new Color(228, 230, 235), 1, true),
                    new EmptyBorder(8, 14, 8, 14)
            ));

            btnSend.setBackground(COLOR_PRIMARY);
            btnSend.setForeground(Color.WHITE);
            btnFile.setBackground(COLOR_SECONDARY);
            btnFile.setForeground(COLOR_TEXT_DARK);
            btnOpenFiles.setBackground(COLOR_SECONDARY);
            btnOpenFiles.setForeground(COLOR_TEXT_DARK);
        }

        if (!showingPlaceholder) {
            txtInput.setForeground(getInputTextColor());
        }

        if (activeConvId != null) {
            renderConversationHistory(activeConvId);
        }
    }

    private void renderConversationHistory(String convId) {
        chatListContainer.removeAll();
        for (String line : core.getHistory(convId)) {
            addBubbleComponent(line);
        }
        chatListContainer.revalidate();
        chatListContainer.repaint();
        scrollToBottom();
    }

    private void addBubbleComponent(String rawLine) {
        Matcher m = MSG_PATTERN.matcher(rawLine);
        String time = "";
        String sender = "";
        String content = rawLine;
        boolean isMine = false;

        if (m.matches()) {
            time = m.group(1).trim();
            sender = m.group(2).trim();
            content = m.group(3).trim();
            isMine = sender.equalsIgnoreCase("Bạn")
                    || (core.getUsername() != null && sender.equals(core.getUsername()));
        }

        // Màu bong bóng theo theme
        Color myBubbleBg, myBubbleText, peerBubbleBg, peerBubbleText, timeColor, subTextColor;
        if (THEME_GALAXY.equals(activeTheme)) {
            myBubbleBg = new Color(99, 102, 241);
            myBubbleText = Color.WHITE;
            peerBubbleBg = new Color(30, 41, 59);
            peerBubbleText = new Color(241, 245, 249);
            timeColor = new Color(148, 163, 184);
            subTextColor = new Color(165, 180, 252);
        } else if (THEME_PINK.equals(activeTheme)) {
            myBubbleBg = new Color(236, 72, 153);
            myBubbleText = Color.WHITE;
            peerBubbleBg = Color.WHITE;
            peerBubbleText = new Color(136, 19, 55);
            timeColor = new Color(190, 24, 93);
            subTextColor = new Color(219, 39, 119);
        } else {
            myBubbleBg = COLOR_PRIMARY;
            myBubbleText = Color.WHITE;
            peerBubbleBg = new Color(240, 242, 245);
            peerBubbleText = COLOR_TEXT_DARK;
            timeColor = COLOR_TEXT_MUTED;
            subTextColor = new Color(0, 100, 210);
        }

        JPanel row = new JPanel(new BorderLayout());
        row.setOpaque(false);
        row.setBorder(new EmptyBorder(3, 0, 3, 0));

        JPanel bubbleStack = new JPanel();
        bubbleStack.setLayout(new BoxLayout(bubbleStack, BoxLayout.Y_AXIS));
        bubbleStack.setOpaque(false);

        if (!isMine && !sender.isEmpty()) {
            JLabel lblSender = new JLabel(sender);
            lblSender.setFont(FONT_TIME);
            lblSender.setForeground(timeColor);
            lblSender.setBorder(new EmptyBorder(0, 6, 2, 0));
            lblSender.setAlignmentX(Component.LEFT_ALIGNMENT);
            bubbleStack.add(lblSender);
        }

        BubblePanel bubble = new BubblePanel(isMine ? myBubbleBg : peerBubbleBg, 18);
        bubble.setLayout(new BorderLayout());
        bubble.setBorder(new EmptyBorder(8, 14, 8, 14));

        // Kiểm tra xem có phải tin nhắn nhận tệp không -> render dạng File Card bấm mở trực tiếp
        Matcher fileMatcher = FILE_RECV_PATTERN.matcher(content);
        if (fileMatcher.matches()) {
            String fileName = fileMatcher.group(1).trim();
            String status = fileMatcher.group(2).trim();
            String filePath = fileMatcher.group(3).trim();

            JPanel fileCard = new JPanel(new GridLayout(2, 1, 0, 2));
            fileCard.setOpaque(false);
            JLabel lblName = new JLabel("Tệp: " + fileName);
            lblName.setFont(FONT_BOLD);
            lblName.setForeground(isMine ? myBubbleText : peerBubbleText);
            JLabel lblInfo = new JLabel(status + "  •  Nhấn để mở");
            lblInfo.setFont(FONT_TIME);
            lblInfo.setForeground(isMine ? new Color(226, 232, 240) : subTextColor);
            fileCard.add(lblName);
            fileCard.add(lblInfo);

            bubble.add(fileCard, BorderLayout.CENTER);
            bubble.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            bubble.setToolTipText("Nhấn để mở: " + filePath);
            bubble.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    openFileOrParent(filePath);
                }
            });
        } else {
            // Tính chiều rộng thông minh: tin ngắn ôm sát chữ, tin dài tự ngắt dòng tại 340px
            FontMetrics fm = getFontMetrics(FONT_REGULAR);
            int maxWidth = 340;
            String escaped = content.replace("&", "&amp;")
                    .replace("<", "&lt;")
                    .replace(">", "&gt;")
                    .replace("\n", "<br>");
            int textWidth = fm.stringWidth(content);
            String html = (textWidth > maxWidth)
                    ? "<html><body style='width: " + maxWidth + "px;'>" + escaped + "</body></html>"
                    : "<html>" + escaped + "</html>";

            JLabel lblMsg = new JLabel(html);
            lblMsg.setFont(FONT_REGULAR);
            lblMsg.setForeground(isMine ? myBubbleText : peerBubbleText);
            bubble.add(lblMsg, BorderLayout.CENTER);
        }

        bubble.setAlignmentX(isMine ? Component.RIGHT_ALIGNMENT : Component.LEFT_ALIGNMENT);
        bubbleStack.add(bubble);

        if (!time.isEmpty()) {
            JLabel lblTime = new JLabel(time);
            lblTime.setFont(FONT_TIME);
            lblTime.setForeground(timeColor);
            lblTime.setBorder(new EmptyBorder(2, 6, 0, 6));
            lblTime.setAlignmentX(isMine ? Component.RIGHT_ALIGNMENT : Component.LEFT_ALIGNMENT);
            bubbleStack.add(lblTime);
        }

        row.add(bubbleStack, isMine ? BorderLayout.EAST : BorderLayout.WEST);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height + 10));
        chatListContainer.add(row);
    }

    private void openFileOrParent(String path) {
        try {
            File target = new File(path);
            if (!Desktop.isDesktopSupported()) {
                JOptionPane.showMessageDialog(this, "Đường dẫn tệp: " + target.getAbsolutePath());
                return;
            }
            if (target.exists()) {
                Desktop.getDesktop().open(target);
            } else if (target.getParentFile() != null && target.getParentFile().exists()) {
                Desktop.getDesktop().open(target.getParentFile());
            } else {
                actionOpenReceivedFolder();
            }
        } catch (Exception ex) {
            actionOpenReceivedFolder();
        }
    }

    private void scrollToBottom() {
        SwingUtilities.invokeLater(() -> {
            JScrollBar bar = chatScroll.getVerticalScrollBar();
            bar.setValue(bar.getMaximum());
        });
    }

    private void actionOpenReceivedFolder() {
        String user = core.getUsername();
        File folder = (user != null && !user.isBlank())
                ? new File("received_files", user)
                : new File("received_files");
        if (!folder.exists()) {
            folder.mkdirs();
        }
        try {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(folder);
            } else {
                JOptionPane.showMessageDialog(this, "Thư mục lưu tệp: " + folder.getAbsolutePath());
            }
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Không thể mở thư mục: " + folder.getAbsolutePath());
        }
    }

    private JPanel createCardPanel(String title) {
        JPanel card = new JPanel(new BorderLayout(0, 6));
        card.setBackground(BG_WHITE);
        card.setBorder(BorderFactory.createCompoundBorder(
                new LineBorder(COLOR_BORDER, 1, true),
                new EmptyBorder(10, 10, 10, 10)
        ));
        JLabel lblTitle = new JLabel(title);
        lblTitle.setFont(new Font("Segoe UI", Font.BOLD, 14));
        lblTitle.setForeground(COLOR_TEXT_DARK);
        lblTitle.setBorder(new EmptyBorder(0, 4, 4, 0));
        card.add(lblTitle, BorderLayout.NORTH);
        return card;
    }

    private JButton createStyledButton(String text, boolean isPrimary) {
        JButton btn = new JButton(text) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(getBackground());
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        btn.setFont(FONT_BOLD);
        btn.setFocusPainted(false);
        btn.setContentAreaFilled(false);
        btn.setOpaque(false);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        if (isPrimary) {
            btn.setBackground(COLOR_PRIMARY);
            btn.setForeground(Color.WHITE);
        } else {
            btn.setBackground(COLOR_SECONDARY);
            btn.setForeground(COLOR_TEXT_DARK);
        }
        btn.setBorder(new EmptyBorder(6, 10, 6, 10));
        return btn;
    }

    private static class BubblePanel extends JPanel {
        private final Color bgColor;
        private final int radius;

        BubblePanel(Color bgColor, int radius) {
            this.bgColor = bgColor;
            this.radius = radius;
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(bgColor);
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), radius, radius);
            g2.dispose();
            super.paintComponent(g);
        }
    }

    private static class AvatarLabel extends JLabel {
        private Color bgColor;
        private final int size;
        private boolean showOnlineDot;

        AvatarLabel(String text, Color bgColor, int size, boolean showOnlineDot) {
            super(firstLetter(text), SwingConstants.CENTER);
            this.bgColor = bgColor;
            this.size = size;
            this.showOnlineDot = showOnlineDot;
            setForeground(Color.WHITE);
            setFont(new Font("Segoe UI", Font.BOLD, size / 2 - 2));
            setPreferredSize(new Dimension(size + 2, size + 2));
            setMinimumSize(new Dimension(size + 2, size + 2));
            setMaximumSize(new Dimension(size + 2, size + 2));
        }

        void setLetter(String text) {
            setText(firstLetter(text));
            repaint();
        }

        void setBgColor(Color bgColor) {
            this.bgColor = bgColor;
            repaint();
        }

        void setShowOnlineDot(boolean showOnlineDot) {
            this.showOnlineDot = showOnlineDot;
            repaint();
        }

        private static String firstLetter(String s) {
            if (s == null || s.isBlank()) return "?";
            return s.trim().substring(0, 1).toUpperCase();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(bgColor);
            g2.fillOval(0, 0, size, size);
            g2.dispose();
            super.paintComponent(g);

            if (showOnlineDot) {
                Graphics2D dotG = (Graphics2D) g.create();
                dotG.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int dotSize = 11;
                int x = size - dotSize + 1;
                int y = size - dotSize + 1;
                dotG.setColor(Color.WHITE);
                dotG.fillOval(x - 1, y - 1, dotSize + 2, dotSize + 2);
                dotG.setColor(COLOR_ONLINE);
                dotG.fillOval(x, y, dotSize, dotSize);
                dotG.dispose();
            }
        }
    }

    private static class ContactCellRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                      boolean isSelected, boolean cellHasFocus) {
            JPanel panel = new JPanel(new BorderLayout(10, 0));
            panel.setBorder(new EmptyBorder(6, 8, 6, 8));
            panel.setBackground(isSelected ? BG_SELECTED : BG_WHITE);

            String entry = String.valueOf(value);
            boolean isOnline = entry.toUpperCase().contains("ONLINE");
            int idx = entry.indexOf(" [");
            String name = idx > 0 ? entry.substring(0, idx) : entry;
            String status = idx > 0 ? entry.substring(idx + 2, entry.length() - 1) : "";

            AvatarLabel avatar = new AvatarLabel(name, isOnline ? COLOR_PRIMARY : COLOR_OFFLINE, 36, isOnline);

            JPanel textPanel = new JPanel(new GridLayout(2, 1));
            textPanel.setOpaque(false);
            JLabel lblName = new JLabel(name);
            lblName.setFont(FONT_BOLD);
            lblName.setForeground(COLOR_TEXT_DARK);
            JLabel lblStatus = new JLabel(status);
            lblStatus.setFont(FONT_SUB);
            lblStatus.setForeground(isOnline ? COLOR_ONLINE : COLOR_TEXT_MUTED);
            textPanel.add(lblName);
            textPanel.add(lblStatus);

            panel.add(avatar, BorderLayout.WEST);
            panel.add(textPanel, BorderLayout.CENTER);
            return panel;
        }
    }

    private static class GroupCellRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                      boolean isSelected, boolean cellHasFocus) {
            JPanel panel = new JPanel(new BorderLayout(10, 0));
            panel.setBorder(new EmptyBorder(6, 8, 6, 8));
            panel.setBackground(isSelected ? BG_SELECTED : BG_WHITE);

            String groupName = String.valueOf(value);
            AvatarLabel avatar = new AvatarLabel("#", new Color(124, 58, 237), 34, false);
            JLabel lblName = new JLabel(groupName);
            lblName.setFont(FONT_BOLD);
            lblName.setForeground(COLOR_TEXT_DARK);

            panel.add(avatar, BorderLayout.WEST);
            panel.add(lblName, BorderLayout.CENTER);
            return panel;
        }
    }

    public void showLoginDialog() {
        JTextField txtHost = new JTextField("127.0.0.1");
        JTextField txtPort = new JTextField("8443");
        JTextField txtUser = new JTextField();
        JPasswordField txtPass = new JPasswordField();

        JPanel form = new JPanel(new GridLayout(4, 2, 8, 8));
        form.setBorder(new EmptyBorder(8, 8, 8, 8));
        form.add(new JLabel("Server IP:"));
        form.add(txtHost);
        form.add(new JLabel("Cổng TLS:"));
        form.add(txtPort);
        form.add(new JLabel("Tên tài khoản:"));
        form.add(txtUser);
        form.add(new JLabel("Mật khẩu:"));
        form.add(txtPass);

        Object[] options = {"Đăng nhập", "Đăng ký", "Thoát"};
        int choice = JOptionPane.showOptionDialog(
                this, form, "Xác thực E2EE Chat",
                JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE,
                null, options, options[0]
        );

        if (choice == 2 || choice == JOptionPane.CLOSED_OPTION) {
            System.exit(0);
        }

        boolean isRegister = (choice == 1);
        String host = txtHost.getText().trim();
        int port = Integer.parseInt(txtPort.getText().trim());
        String user = txtUser.getText().trim();
        String pass = new String(txtPass.getPassword());

        try {
            core.connect(host, port);
            core.authenticate(isRegister, user, pass);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this,
                    "Lỗi kết nối/xác thực (kiểm tra Server đã chạy & đúng mật khẩu khóa cục bộ):\n" + ex.getMessage(),
                    "Lỗi", JOptionPane.ERROR_MESSAGE);
            showLoginDialog();
        }
    }

    private String extractUsername(String listEntry) {
        int idx = listEntry.indexOf(" [");
        return idx > 0 ? listEntry.substring(0, idx) : listEntry;
    }

    private void openConversation(String convId, String headerText, String subtitleText) {
        activeConvId = convId;
        lblActiveChat.setText(headerText);
        lblChatSubtitle.setText(subtitleText);

        String savedTheme = conversationThemes.getOrDefault(convId, THEME_DEFAULT);
        updatingThemeBox = true;
        cbTheme.setSelectedItem(savedTheme);
        updatingThemeBox = false;
        applyChatTheme(savedTheme);
    }

    private void actionAddContact() {
        String peer = JOptionPane.showInputDialog(this, "Nhập tên tài khoản cần kết bạn:");
        if (peer == null || peer.isBlank()) return;
        try {
            core.addContact(peer);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Lỗi", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void actionShowFingerprint() {
        String selected = contactList.getSelectedValue();
        try {
            StringBuilder msg = new StringBuilder();
            msg.append("Vân tay khóa SHA-256 của bạn (").append(core.getUsername()).append("):\n");
            msg.append(core.getMyFingerprint()).append("\n\n");
            if (selected != null) {
                String peer = extractUsername(selected);
                msg.append("Vân tay khóa SHA-256 của ").append(peer).append(":\n");
                msg.append(core.getPeerFingerprint(peer)).append("\n\n");
                msg.append("Hãy đối chiếu trực tiếp hai mã này để xác nhận không có tấn công MITM.");
            } else {
                msg.append("(Chọn một người trong danh bạ để xem vân tay khóa của họ)");
            }
            JOptionPane.showMessageDialog(this, msg.toString(), "Đối chiếu Vân tay Khóa (Key Fingerprint)",
                    JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Lỗi", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void actionCreateGroup() {
        String groupId = JOptionPane.showInputDialog(this, "Nhập tên nhóm mới:");
        if (groupId == null || groupId.isBlank()) return;

        List<String> contacts = new ArrayList<>(core.getContactPublicKeys().keySet());
        if (contacts.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Bạn cần có ít nhất 1 người trong danh bạ để tạo nhóm.");
            return;
        }

        JList<String> memberPicker = new JList<>(contacts.toArray(new String[0]));
        memberPicker.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        int ok = JOptionPane.showConfirmDialog(this, new JScrollPane(memberPicker),
                "Giữ Ctrl để chọn thành viên vào nhóm " + groupId, JOptionPane.OK_CANCEL_OPTION);
        if (ok != JOptionPane.OK_OPTION) return;

        List<String> chosen = memberPicker.getSelectedValuesList();
        if (chosen.isEmpty()) return;

        try {
            core.createGroup(groupId.trim(), chosen);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Lỗi tạo nhóm", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void actionRemoveMember() {
        String groupId = groupList.getSelectedValue();
        if (groupId == null) {
            JOptionPane.showMessageDialog(this, "Hãy chọn một nhóm trước.");
            return;
        }
        List<String> others = core.getGroupManager().getGroupMembers(groupId).stream()
                .filter(m -> !m.equals(core.getUsername())).toList();
        if (others.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Không có thành viên khác trong nhóm.");
            return;
        }
        String target = (String) JOptionPane.showInputDialog(
                this, "Chọn thành viên cần xóa (hệ thống sẽ tự động xoay vòng khóa AES nhóm):",
                "Xóa thành viên & Key Rotation", JOptionPane.PLAIN_MESSAGE,
                null, others.toArray(), others.get(0));
        if (target == null) return;

        try {
            core.removeMemberFromGroup(groupId, target);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Lỗi", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void actionSendMessage() {
        if (activeConvId == null) {
            JOptionPane.showMessageDialog(this, "Hãy chọn người nhận hoặc nhóm.");
            return;
        }
        if (showingPlaceholder) return;
        String text = txtInput.getText().trim();
        if (text.isEmpty()) return;
        txtInput.setText("");

        try {
            if (activeConvId.startsWith("DM:")) {
                core.sendDirectMessage(activeConvId.substring(3), text);
            } else if (activeConvId.startsWith("GRP:")) {
                core.sendGroupMessage(activeConvId.substring(4), text);
            }
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Lỗi gửi tin: " + ex.getMessage(), "Lỗi", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void actionSendFile() {
        if (activeConvId == null) {
            JOptionPane.showMessageDialog(this, "Hãy chọn người nhận hoặc nhóm trước khi gửi tệp.");
            return;
        }
        JFileChooser chooser = new JFileChooser();
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File file = chooser.getSelectedFile();
        if (file.length() > 10 * 1024 * 1024) {
            JOptionPane.showMessageDialog(this, "Chỉ hỗ trợ tệp dưới 10MB.");
            return;
        }

        boolean isGroup = activeConvId.startsWith("GRP:");
        String target = activeConvId.substring(isGroup ? 4 : 3);
        new Thread(() -> {
            try {
                core.sendFile(target, isGroup, file);
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        JOptionPane.showMessageDialog(this, "Lỗi gửi tệp: " + ex.getMessage()));
            }
        }).start();
    }

    @Override
    public void onAuthResult(boolean success, String message) {
        SwingUtilities.invokeLater(() -> {
            if (success) {
                authenticated = true;
                setTitle("E2EE Chat - Tài khoản: " + core.getUsername() + " [TLS + RSA-2048 + AES-256-GCM]");
                setVisible(true);
            } else {
                JOptionPane.showMessageDialog(this, message, "Xác thực thất bại", JOptionPane.WARNING_MESSAGE);
                core.disconnect();
                showLoginDialog();
            }
        });
    }

    @Override
    public void onContactsUpdated() {
        SwingUtilities.invokeLater(() -> {
            String prev = contactList.getSelectedValue();
            contactListModel.clear();
            for (Map.Entry<String, String> e : core.getContactStatuses().entrySet()) {
                contactListModel.addElement(e.getKey() + " [" + e.getValue() + "]");
            }
            if (prev != null) {
                String prevUser = extractUsername(prev);
                for (int i = 0; i < contactListModel.size(); i++) {
                    if (extractUsername(contactListModel.get(i)).equals(prevUser)) {
                        contactList.setSelectedIndex(i);
                        break;
                    }
                }
            }
        });
    }

    @Override
    public void onGroupsUpdated() {
        SwingUtilities.invokeLater(() -> {
            groupListModel.clear();
            for (String gid : core.getGroupManager().getAllGroupIds()) {
                groupListModel.addElement(gid);
            }
        });
    }

    @Override
    public void onMessageAppended(String conversationId, String formattedLine) {
        SwingUtilities.invokeLater(() -> {
            if (conversationId.equals(activeConvId)) {
                addBubbleComponent(formattedLine);
                chatListContainer.revalidate();
                chatListContainer.repaint();
                scrollToBottom();
            }
        });
    }

    @Override
    public void onSystemNotice(String message) {
        SwingUtilities.invokeLater(() -> {
            if (authenticated) {
                JOptionPane.showMessageDialog(this, message, "Thông báo", JOptionPane.INFORMATION_MESSAGE);
            }
        });
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {}
            ChatClientFrame frame = new ChatClientFrame();
            frame.showLoginDialog();
        });
    }
}