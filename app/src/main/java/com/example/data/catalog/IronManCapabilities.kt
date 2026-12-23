package com.example.data.catalog

enum class CapabilityStatus(val label: String) {
    LIVE("LIVE ON DEVICE"),
    LOCAL("LOCAL / OFFLINE"),
    BRIDGE("HARDWARE BRIDGE"),
    SIMULATED_HUD("HUD TELEMETRY"),
}

data class IronManItem(
    val number: Int,
    val title: String,
    val status: CapabilityStatus,
    val sampleCommand: String,
)

data class IronManDomain(
    val id: Int,
    val title: String,
    val items: List<IronManItem>,
)

/**
 * Exact 11-domain / 71-feature J.A.R.V.I.S. capability matrix with honest runtime classification.
 */
object IronManCapabilities {
    val domains: List<IronManDomain> = listOf(
        IronManDomain(
            1, "Voice Intelligence", listOf(
                IronManItem(1, "Natural human-like voice conversations", CapabilityStatus.LIVE, "Hello Javries"),
                IronManItem(2, "Wake-word activation (\"JARVIS\")", CapabilityStatus.LIVE, "Hey Jarvis status"),
                IronManItem(3, "Understands natural language commands", CapabilityStatus.LIVE, "Set a 5 minute timer"),
                IronManItem(4, "Answers questions intelligently", CapabilityStatus.LIVE, "Explain quantum computing"),
                IronManItem(5, "Remembers previous conversations", CapabilityStatus.LIVE, "What did we talk about?"),
                IronManItem(6, "Understands context and user intentions", CapabilityStatus.LIVE, "Continue that code"),
                IronManItem(7, "Speaks proactively when necessary", CapabilityStatus.LIVE, "Call me briefing"),
            ),
        ),
        IronManDomain(
            2, "Computer & System Control", listOf(
                IronManItem(8, "Controls Android OS & apps by voice", CapabilityStatus.LIVE, "Go home"),
                IronManItem(9, "Opens and manages applications", CapabilityStatus.LIVE, "Open YouTube"),
                IronManItem(10, "Opens files & downloads (SAF)", CapabilityStatus.LIVE, "Open files"),
                IronManItem(11, "Controls operating system functions", CapabilityStatus.LIVE, "Turn on flashlight"),
                IronManItem(12, "Executes multiple commands", CapabilityStatus.LIVE, "Turn on flashlight and set timer"),
                IronManItem(13, "Monitors system performance", CapabilityStatus.LIVE, "Run full diagnostic"),
                IronManItem(14, "Manages background processes", CapabilityStatus.LOCAL, "Watchdog monitoring"),
            ),
        ),
        IronManDomain(
            3, "Intelligent Agent Capabilities", listOf(
                IronManItem(15, "Autonomous task execution", CapabilityStatus.LIVE, "Run night protocol"),
                IronManItem(16, "Multi-step task planning", CapabilityStatus.LIVE, "Dim screen and add task"),
                IronManItem(17, "Breaks complicated tasks into smaller tasks", CapabilityStatus.LIVE, "Plan launching my app"),
                IronManItem(18, "Executes tasks without constant supervision", CapabilityStatus.LIVE, "Activate deep work protocol"),
                IronManItem(19, "Reports task completion", CapabilityStatus.LIVE, "Read today's tasks"),
                IronManItem(20, "Detects problems and suggests solutions", CapabilityStatus.LIVE, "Run ultron diagnostic"),
                IronManItem(21, "Prioritizes important tasks", CapabilityStatus.LIVE, "Prioritize my tasks"),
            ),
        ),
        IronManDomain(
            4, "Holographic Interface", listOf(
                IronManItem(22, "3D holographic user interface", CapabilityStatus.LIVE, "Show orb"),
                IronManItem(23, "Interactive floating displays", CapabilityStatus.LIVE, "Open chat"),
                IronManItem(24, "Real-time information visualization", CapabilityStatus.LIVE, "Show status"),
                IronManItem(25, "Live reactive orb manipulation", CapabilityStatus.LIVE, "Tap or speak to orb"),
                IronManItem(26, "Voice-controlled interface", CapabilityStatus.LIVE, "Open smart home"),
                IronManItem(27, "Multiple information panels", CapabilityStatus.LIVE, "Open logs"),
                IronManItem(28, "Futuristic HUD interface", CapabilityStatus.LIVE, "Show matrix"),
            ),
        ),
        IronManDomain(
            5, "Security & Surveillance", listOf(
                IronManItem(29, "Biometric / device face lock", CapabilityStatus.LIVE, "Lock vault"),
                IronManItem(30, "Identity verification", CapabilityStatus.LIVE, "Unlock vault"),
                IronManItem(31, "Camera monitoring launcher", CapabilityStatus.LIVE, "Open camera"),
                IronManItem(32, "Object recognition", CapabilityStatus.LIVE, "Scan image"),
                IronManItem(33, "Environmental monitoring", CapabilityStatus.BRIDGE, "Check home sensors"),
                IronManItem(34, "Security alerts", CapabilityStatus.LIVE, "Show security logs"),
                IronManItem(35, "Access-control management", CapabilityStatus.LIVE, "Lock vault"),
            ),
        ),
        IronManDomain(
            6, "Computer Vision", listOf(
                IronManItem(36, "Camera photo analysis", CapabilityStatus.LIVE, "Scan image"),
                IronManItem(37, "Object detection & labeling", CapabilityStatus.LIVE, "Analyze this photo"),
                IronManItem(38, "Scene understanding", CapabilityStatus.LIVE, "Describe this scene"),
                IronManItem(39, "Image & OCR text analysis", CapabilityStatus.LIVE, "Read text in image"),
                IronManItem(40, "Video camera launcher & frame scan", CapabilityStatus.LIVE, "Open video camera"),
                IronManItem(41, "Spatial awareness via sensors", CapabilityStatus.LOCAL, "Show status"),
            ),
        ),
        IronManDomain(
            7, "Research & Information", listOf(
                IronManItem(42, "Internet information retrieval", CapabilityStatus.LIVE, "Search latest AI news"),
                IronManItem(43, "Real-time information analysis", CapabilityStatus.LIVE, "Analyze this topic"),
                IronManItem(44, "Technical research", CapabilityStatus.LIVE, "Explain Kotlin flows"),
                IronManItem(45, "Data processing", CapabilityStatus.LIVE, "Summarize this list"),
                IronManItem(46, "Information summarization", CapabilityStatus.LIVE, "Summarize what I need today"),
                IronManItem(47, "Scientific calculations", CapabilityStatus.LOCAL, "Calculate sqrt(144) + 25"),
            ),
        ),
        IronManDomain(
            8, "Smart Home & Device Control", listOf(
                IronManItem(48, "Smart home automation", CapabilityStatus.BRIDGE, "Open smart home"),
                IronManItem(49, "Lighting control (CH-1)", CapabilityStatus.BRIDGE, "Turn on light"),
                IronManItem(50, "Fan / climate control (CH-2)", CapabilityStatus.BRIDGE, "Turn on fan"),
                IronManItem(51, "Device monitoring", CapabilityStatus.BRIDGE, "Check smart home hub"),
                IronManItem(52, "Connected-device management", CapabilityStatus.BRIDGE, "Turn off all relays"),
            ),
        ),
        IronManDomain(
            9, "Memory & Personalization", listOf(
                IronManItem(53, "Long-term memory", CapabilityStatus.LOCAL, "Remember my car plate is 1234"),
                IronManItem(54, "Remembers user preferences", CapabilityStatus.LOCAL, "Remember I prefer dark mode"),
                IronManItem(55, "Learns from conversation context", CapabilityStatus.LIVE, "Recall what I said"),
                IronManItem(56, "Personalized responses (HI BOSS)", CapabilityStatus.LIVE, "Hi Javries"),
                IronManItem(57, "Conversation history management", CapabilityStatus.LOCAL, "New chat"),
            ),
        ),
        IronManDomain(
            10, "Advanced Iron Man Capabilities", listOf(
                IronManItem(58, "Suit system telemetry console", CapabilityStatus.SIMULATED_HUD, "Suit status"),
                IronManItem(59, "Armor / device diagnostics", CapabilityStatus.LIVE, "Run armor diagnostics"),
                IronManItem(60, "Power & thermal core monitoring", CapabilityStatus.LIVE, "Check power core"),
                IronManItem(61, "Navigation & maps route monitoring", CapabilityStatus.LIVE, "Open maps to airport"),
                IronManItem(62, "Environmental & anomaly analysis", CapabilityStatus.LIVE, "Threat scan"),
                IronManItem(63, "Real-time tactical status HUD", CapabilityStatus.LIVE, "Tactical status"),
                IronManItem(64, "Laboratory ESP8266/Pi automation", CapabilityStatus.BRIDGE, "Open lab relays"),
                IronManItem(65, "Robotic relay coordination", CapabilityStatus.BRIDGE, "Turn on relay 4"),
            ),
        ),
        IronManDomain(
            11, "Advanced Intelligence", listOf(
                IronManItem(66, "Predictive battery & system analysis", CapabilityStatus.LOCAL, "Predict battery"),
                IronManItem(67, "Decision-support capabilities", CapabilityStatus.LIVE, "What should I focus on?"),
                IronManItem(68, "Context-aware assistance", CapabilityStatus.LIVE, "Suggest next action"),
                IronManItem(69, "Continuous system monitoring", CapabilityStatus.LOCAL, "Watchdog status"),
                IronManItem(70, "Intelligent briefing notifications", CapabilityStatus.LIVE, "Schedule morning briefing"),
                IronManItem(71, "Voice-controlled multitasking", CapabilityStatus.LIVE, "Open chat and check battery"),
            ),
        ),
    )

    val totalCount: Int
        get() = domains.sumOf { it.items.size }
}
