package com.instagrum.local.simulation

internal val creators by lazy { List(9) { com.instagrum.local.simulation.CommentGenerator.person(86000 + it) } }
