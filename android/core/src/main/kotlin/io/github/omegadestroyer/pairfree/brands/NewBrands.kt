package io.github.omegadestroyer.pairfree.brands

import io.github.omegadestroyer.pairfree.protocol.newbrands.NewBrand
import io.github.omegadestroyer.pairfree.protocol.newbrands.NewBrands as NewBrandCatalog
import io.github.omegadestroyer.pairfree.rows.NewBrandRows
import io.github.omegadestroyer.pairfree.rows.RowData

/**
 * The core side of the upstream-0.45 brands, additive and dormant: recognition and the shared
 * rows are ready, but no [BrandSpec] is registered in [Brands.ALL] yet. Registering one needs a
 * [io.github.omegadestroyer.pairfree.protocol.Maker] entry, the brand's generated model table
 * (`data/<brand>/`, outside this front's scope), its session, and a hardware test; until then a
 * device of one of these brands is recognised here for a report, never offered as controlled.
 * HONOR already works through [HuaweiSpec]; this does not move it. QCY and Profiles are untouched.
 */
object NewBrandCore {
    /** Every upstream-0.45 brand, in upstream's order. */
    val ALL: List<NewBrand> = NewBrand.entries

    /** The brands still awaiting a hardware test in Sonin: all of them. */
    val awaitingHardware: List<NewBrand> = ALL.filter { it.awaitingHardware }

    /** The shared, already-translated rows each new brand starts from. */
    val rows: RowData = NewBrandRows.data

    /** The new brand a paired device's Bluetooth [name] is, or null; whole words only, never guessed. */
    fun fromName(name: String): NewBrand? = NewBrandCatalog.fromName(name)

    /** The maker's own app for [brand], which holds the control channel while it is open. */
    fun officialApp(brand: NewBrand): String = brand.officialApp
}
