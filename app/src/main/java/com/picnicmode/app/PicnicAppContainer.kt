package com.picnicmode.app

import android.content.Context
import com.picnicmode.app.crypto.PicnicCrypto
import com.picnicmode.app.data.PicnicDatabase
import com.picnicmode.app.data.PicnicPreferences
import com.picnicmode.app.lock.LockController
import com.picnicmode.app.lock.PackageResolver
import com.picnicmode.app.qr.QrGenerator
import com.picnicmode.app.session.SessionManager

class PicnicAppContainer(context: Context) {
    val crypto = PicnicCrypto()
    val teacherSigner: PicnicCrypto.TeacherSigner = PicnicCrypto.AndroidKeyStoreTeacherSigner()
    val prefs = PicnicPreferences(context)
    val database = PicnicDatabase.create(context)
    val dao = database.picnicDao()
    val packageResolver = PackageResolver(context)
    val lockController = LockController(context, packageResolver)
    val qrGenerator = QrGenerator(crypto)
    val sessionManager = SessionManager(
        context = context,
        crypto = crypto,
        prefs = prefs,
        dao = dao,
        packageResolver = packageResolver,
        lockController = lockController,
    )
}
