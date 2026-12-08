package com.faciligo.explainme

import com.faciligo.explainme.domain.ExpliquerUseCase
import org.junit.Assert.assertEquals
import org.junit.Test

/** Les mots proposés à la personne : un verbe pronominal reste en un seul morceau. */
class MotsDeTest {

    @Test
    fun `se et son verbe restent ensemble`() {
        assertEquals(
            listOf("Ils", "vont", "se séparer", "demain"),
            ExpliquerUseCase.motsDe("Ils vont se séparer demain."),
        )
    }

    @Test
    fun `la majuscule ne change rien`() {
        assertEquals(listOf("Se séparer", "est", "difficile"), ExpliquerUseCase.motsDe("Se séparer est difficile"))
    }

    @Test
    fun `sich et son verbe en allemand`() {
        assertEquals(listOf("Er", "will", "sich freuen"), ExpliquerUseCase.motsDe("Er will sich freuen"))
    }

    @Test
    fun `se en fin de phrase reste seul`() {
        assertEquals(listOf("Il", "faut", "se"), ExpliquerUseCase.motsDe("Il faut se"))
    }

    @Test
    fun `une elision reste un seul mot comme avant`() {
        assertEquals(listOf("Elle", "s'appelle", "Léa"), ExpliquerUseCase.motsDe("Elle s'appelle Léa"))
    }

    @Test
    fun `me te nous vous ne sont pas colles au mot suivant`() {
        assertEquals(listOf("Il", "nous", "aide"), ExpliquerUseCase.motsDe("Il nous aide"))
    }

    @Test
    fun `les doublons sont retires`() {
        assertEquals(listOf("le", "chat"), ExpliquerUseCase.motsDe("le chat le chat"))
    }
}
