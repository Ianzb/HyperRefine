package cn.ianzb.hyperrefine.ui.screen.features

import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureDeclarationsTest {
    @Test fun pageAndCatalogReuseOneImmutableDeclarationList() {
        val specs = featureSpecs()
        assertSame(specs, featureSpecs())
        assertSame(specs.first(), featureSpec(specs.first().key))
        val error = runCatching { (specs as MutableList).add(specs.first()) }.exceptionOrNull()
        assertTrue(error is UnsupportedOperationException)
    }
}
