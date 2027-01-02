package client;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class ChatClientFrame extends JFrame implements ChatClientCore.ClientListener {
    private final ChatClientCore core;

    private final DefaultListModel<String> contactListModel = new DefaultListModel<>();
    private final JList<String> contactList = new JList<>(contactListModel);

    private final DefaultListModel<String> groupListModel = new DefaultListModel<>();
    private final JList<String> groupList = new JList<>(groupListModel);

    private final JLabel lblActiveChat = new JLabel("Chọn bạn bè hoặc nhóm để bắt đầu chat E2EE");
    private final JTextArea txtChatArea = new JTextArea();
    private final JTextField txtInput = new JTextField();

    private String activeConvId = null; // "DM:user" hoặc "GRP:groupId"
    private boolean authenticated = false;

    public ChatClientFrame() {
        super("E2EE Chat Client (TLS + RSA-2048 + AES-256-GCM)");
        this.core = new ChatClientCore(this);
        initUI();
        setSize(960, 620);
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
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(new EmptyBorder(10, 10, 10, 10));
        setContentPane(root);

        // Cột trái: Danh bạ 1-1 & Danh sách nhóm
        JPanel leftPanel = new JPanel(new GridLayout(2, 1, 0, 10));
        leftPanel.setPreferredSize(new Dimension(260, 0));

        // Panel Danh bạ
        JPanel contactPanel = new JPanel(new BorderLayout(4, 4));
        contactPanel.setBorder(BorderFactory.createTitledBorder("Danh bạ (Chat 1-1)"));
        contactList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        contactList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && contactList.getSelectedValue() != null) {
                groupList.clearSelection();
                String peer = extractUsername(contactList.getSelectedValue());
                openConversation("DM:" + peer, "Chat 1-1 E2EE với: " + peer);
            }
        });
        contactPanel.add(new JScrollPane(contactList), BorderLayout.CENTER);

        JPanel contactBtns = new JPanel(new GridLayout(1, 2, 4, 0));
        JButton btnAddContact = new JButton("+ Thêm bạn");
        JButton btnFingerprint = new JButton("Vân tay khóa");
        btnAddContact.addActionListener(e -> actionAddContact());
        btnFingerprint.addActionListener(e -> actionShowFingerprint());
        contactBtns.add(btnAddContact);
        contactBtns.add(btnFingerprint);
        contactPanel.add(contactBtns, BorderLayout.SOUTH);

        // Panel Nhóm
        JPanel groupPanel = new JPanel(new BorderLayout(4, 4));
        groupPanel.setBorder(BorderFactory.createTitledBorder("Nhóm Chat E2EE"));
        groupList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        groupList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && groupList.getSelectedValue() != null) {
                contactList.clearSelection();
                String groupId = groupList.getSelectedValue();
                List<String> members = core.getGroupManager().getGroupMembers(groupId);
                openConversation("GRP:" + groupId, "Nhóm E2EE [" + groupId + "] - TV: " + String.join(", ", members));
            }
        });
        groupPanel.add(new JScrollPane(groupList), BorderLayout.CENTER);

        JPanel groupBtns = new JPanel(new GridLayout(1, 2, 4, 0));
        JButton btnCreateGroup = new JButton("+ Tạo nhóm");
        JButton btnKickMember = new JButton("Xóa TV / Đổi khóa");
        btnCreateGroup.addActionListener(e -> actionCreateGroup());
        btnKickMember.addActionListener(e -> actionRemoveMember());
        groupBtns.add(btnCreateGroup);
        groupBtns.add(btnKickMember);
        groupPanel.add(groupBtns, BorderLayout.SOUTH);

        leftPanel.add(contactPanel);
        leftPanel.add(groupPanel);
        root.add(leftPanel, BorderLayout.WEST);

        // Cột phải: Khung hội thoại
        JPanel rightPanel = new JPanel(new BorderLayout(6, 6));
        lblActiveChat.setFont(lblActiveChat.getFont().deriveFont(Font.BOLD, 14f));
        lblActiveChat.setBorder(new EmptyBorder(4, 6, 4, 6));
        rightPanel.add(lblActiveChat, BorderLayout.NORTH);

        txtChatArea.setEditable(false);
        txtChatArea.setLineWrap(true);
        txtChatArea.setWrapStyleWord(true);
        txtChatArea.setFont(new Font("Monospaced", Font.PLAIN, 13));
        rightPanel.add(new JScrollPane(txtChatArea), BorderLayout.CENTER);

        JPanel inputPanel = new JPanel(new BorderLayout(6, 0));
        JButton btnFile = new JButton("Gửi tệp");
        JButton btnSend = new JButton("Gửi");
        btnFile.addActionListener(e -> actionSendFile());
        btnSend.addActionListener(e -> actionSendMessage());
        txtInput.addActionListener(e -> actionSendMessage());

        JPanel actionBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        actionBtns.add(btnFile);
        actionBtns.add(btnSend);

        inputPanel.add(txtInput, BorderLayout.CENTER);
        inputPanel.add(actionBtns, BorderLayout.EAST);
        rightPanel.add(inputPanel, BorderLayout.SOUTH);

        root.add(rightPanel, BorderLayout.CENTER);
    }

    public void showLoginDialog() {
        JTextField txtHost = new JTextField("127.0.0.1");
        JTextField txtPort = new JTextField("8443");
        JTextField txtUser = new JTextField();
        JPasswordField txtPass = new JPasswordField();

        JPanel form = new JPanel(new GridLayout(4, 2, 6, 6));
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

    private void openConversation(String convId, String headerText) {
        activeConvId = convId;
        lblActiveChat.setText(headerText);
        txtChatArea.setText("");
        for (String line : core.getHistory(convId)) {
            txtChatArea.append(line + "\n");
        }
        txtChatArea.setCaretPosition(txtChatArea.getDocument().getLength());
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
                txtChatArea.append(formattedLine + "\n");
                txtChatArea.setCaretPosition(txtChatArea.getDocument().getLength());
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
