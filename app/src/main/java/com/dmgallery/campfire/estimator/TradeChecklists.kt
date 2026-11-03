package com.dmgallery.campfire.estimator

object TradeChecklists {
    val items: Map<String, List<String>> = mapOf(
        Phases.PLUMBING to listOf(
            "supply stops/shutoff valves",
            "supply lines",
            "P-trap",
            "vent",
            "fittings",
            "primer/cement",
            "teflon tape",
            "hangers",
            "access panel"
        ),
        Phases.ELECTRICAL to listOf(
            "boxes",
            "devices",
            "cover plates",
            "wire",
            "breakers",
            "connectors/wire nuts",
            "staples/clips",
            "GFCI/AFCI where required",
            "labels",
            "permit/inspection"
        ),
        Phases.FRAMING to listOf(
            "hangers/connectors",
            "structural fasteners",
            "blocking",
            "sheathing",
            "flashing",
            "house wrap"
        ),
        Phases.DRYWALL to listOf(
            "board",
            "screws",
            "tape",
            "mud",
            "corner bead",
            "primer"
        ),
        Phases.PAINT to listOf(
            "primer",
            "paint",
            "tape",
            "drop cloths",
            "caulk"
        ),
        Phases.DEMO to listOf(
            "bags",
            "dumpster/disposal",
            "protection"
        ),
        Phases.FIXTURES to listOf(
            "wax ring/supply/sealant/anchors as relevant"
        ),
        Phases.HVAC to listOf(
            "duct",
            "register",
            "sealant",
            "hangers"
        ),
        Phases.INSULATION to listOf(
            "batts",
            "vapor barrier",
            "sealant"
        ),
        Phases.ROOFING to listOf(
            "underlayment",
            "drip edge",
            "flashing",
            "fasteners",
            "ridge"
        ),
        Phases.SIDING to listOf(
            "wrap",
            "flashing",
            "trim",
            "fasteners",
            "caulk"
        )
    )
}
