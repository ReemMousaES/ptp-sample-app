package com.extremesolution.ptpsample

import android.graphics.Bitmap
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class PhotoAdapter(
    private var photos: List<CapturedPhoto>,
    private val onPhotoClick: (CapturedPhoto) -> Unit
) : RecyclerView.Adapter<PhotoAdapter.PhotoViewHolder>() {

    class PhotoViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val photoImageView: ImageView = itemView.findViewById(R.id.photoImageView)
        val photoNameText: TextView = itemView.findViewById(R.id.photoNameText)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PhotoViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_photo, parent, false)
        return PhotoViewHolder(view)
    }

    override fun onBindViewHolder(holder: PhotoViewHolder, position: Int) {
        val photo = photos[position]
        
        // Set image (prefer thumbnail, fallback to full image)
        val imageToShow = photo.thumbnail ?: photo.fullImage
        if (imageToShow != null) {
            holder.photoImageView.setImageBitmap(imageToShow)
        } else {
            holder.photoImageView.setImageResource(android.R.drawable.ic_menu_camera)
        }
        
        // Set filename or default text
        holder.photoNameText.text = photo.filename ?: "Photo ${position + 1}"
        
        // Set click listener
        holder.itemView.setOnClickListener {
            onPhotoClick(photo)
        }
    }

    override fun getItemCount(): Int = photos.size

}
