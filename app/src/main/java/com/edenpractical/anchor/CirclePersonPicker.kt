package com.edenpractical.anchor

/** Presentation only: no contact lookup, credentials, network or sharing. */
internal object CirclePersonPicker {
    fun selected(pairs:List<CirclePair>, choice:String?):CirclePair? =
        if(choice==null) pairs.singleOrNull() else pairs.singleOrNull { it.pairId==choice }

    fun ordered(pairs:List<CirclePair>):List<CirclePair> = pairs.sortedBy { it.pairId }

    fun label(pair:CirclePair,pairs:List<CirclePair>,names:Map<String,String>):String {
        val index=ordered(pairs).indexOfFirst { it.pairId==pair.pairId }
        require(index>=0)
        val name=names[pair.pairId]?.takeIf { it.isNotBlank() }
        if(pairs.size==1) return name?:"You're connected"
        return if(name==null) "Unnamed connection ${index+1}"
            else if(pairs.count { names[it.pairId].equals(name,ignoreCase=true) }>1)
                "$name · Connection ${index+1}" else name
    }

    fun notesFor(pair:CirclePair?,inbox:List<CircleInboxItem>):List<CircleInboxItem> =
        if(pair==null) emptyList() else inbox.filter { it.pairId==pair.pairId }
}
