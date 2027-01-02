package net.ts.taild80ca0.atlas.twa.online

import org.json.JSONObject

/** Remove only the live version observed by this device. */
class RemoveItem(private val publicId: String) : OnlineAction {
    override fun plan(context: PlanContext): ActionPlan {
        val item = context.snapshot.listItems.firstOrNull { it.publicId.equals(publicId, ignoreCase = true) }
            ?: return ActionPlan.Invalid(InvalidAction.ITEM_NOT_FOUND)
        return ActionPlan.Send(context.document(
            "remove_item", """{"public_id":${JSONObject.quote(item.publicId)}}""",
            """{"lock_version":${item.lockVersion}}""",
        ))
    }
}
